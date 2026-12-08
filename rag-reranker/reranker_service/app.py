import asyncio
import hmac
import math
import os
import stat
import threading
from concurrent.futures import ThreadPoolExecutor
from contextlib import asynccontextmanager
from dataclasses import dataclass
from pathlib import Path
from typing import Annotated, Callable, Literal, Protocol

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field, StrictStr, model_validator


MODEL_NAME = "BAAI/bge-reranker-v2-m3"
MAX_REQUEST_BYTES = 1_000_000
MAX_DOCUMENTS = 100
MAX_TOTAL_CHARS = 120_000


@dataclass(frozen=True)
class Settings:
    model_dir: Path
    token_file: Path
    device: Literal["cpu", "mps"] = "cpu"
    cpu_threads: int = 2
    batch_size: int = 2
    max_length: int = 512

    @classmethod
    def from_env(cls) -> "Settings":
        try:
            settings = cls(
                model_dir=Path(os.environ["RERANKER_MODEL_DIR"]),
                token_file=Path(os.environ["RERANKER_TOKEN_FILE"]),
                device=os.environ.get("RERANKER_DEVICE", "cpu"),
                cpu_threads=int(os.environ.get("RERANKER_CPU_THREADS", "2")),
                batch_size=int(os.environ.get("RERANKER_BATCH_SIZE", "2")),
                max_length=int(os.environ.get("RERANKER_MAX_LENGTH", "512")),
            )
            settings.validate()
            return settings
        except (KeyError, ValueError, TypeError):
            raise RuntimeError("Local reranker configuration is invalid") from None

    def validate(self) -> None:
        if not self.model_dir.is_absolute() or not self.token_file.is_absolute():
            raise ValueError("Configuration paths must be absolute")
        if self.device not in {"cpu", "mps"}:
            raise ValueError("Unsupported device")
        if not 1 <= self.cpu_threads <= 8 or not 1 <= self.batch_size <= 8:
            raise ValueError("Inference concurrency settings are invalid")
        if not 32 <= self.max_length <= 1024:
            raise ValueError("Token limit is invalid")


class Candidate(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: Annotated[StrictStr, Field(min_length=1, max_length=128)]
    text: Annotated[StrictStr, Field(min_length=1, max_length=20_000)]

    @model_validator(mode="after")
    def nonblank(self) -> "Candidate":
        if not self.id.strip() or not self.text.strip():
            raise ValueError("Candidate must not be blank")
        return self


class RerankRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    query: Annotated[StrictStr, Field(min_length=1, max_length=2000)]
    documents: Annotated[list[Candidate], Field(min_length=1, max_length=MAX_DOCUMENTS)]
    topN: Annotated[int, Field(strict=True, ge=1, le=20)]

    @model_validator(mode="after")
    def bounded(self) -> "RerankRequest":
        if not self.query.strip() or self.topN > len(self.documents):
            raise ValueError("Query or result count is invalid")
        if len({candidate.id for candidate in self.documents}) != len(self.documents):
            raise ValueError("Candidate identifiers must be unique")
        if sum(len(candidate.text) for candidate in self.documents) > MAX_TOTAL_CHARS:
            raise ValueError("Candidate total length is too large")
        return self


class Scorer(Protocol):
    def score(self, query: str, documents: list[str]) -> list[float]: ...


class TransformersScorer:
    def __init__(self, settings: Settings):
        # These imports intentionally stay outside the HTTP/test-only runtime.
        # No runtime download, executable remote model code, or pickle weights.
        try:
            from reranker_service.snapshot import verify_snapshot
            verify_snapshot(settings.model_dir)
            import torch
            from transformers import AutoModelForSequenceClassification, AutoTokenizer

            if not settings.model_dir.is_dir():
                raise ValueError("Missing local model")
            torch.set_num_threads(settings.cpu_threads)
            if settings.device == "mps" and not torch.backends.mps.is_available():
                raise ValueError("Requested inference device is unavailable")
            self._torch = torch
            self._settings = settings
            self._tokenizer = AutoTokenizer.from_pretrained(
                str(settings.model_dir), local_files_only=True, trust_remote_code=False,
            )
            self._model = AutoModelForSequenceClassification.from_pretrained(
                str(settings.model_dir), local_files_only=True, trust_remote_code=False,
                use_safetensors=True,
            )
            self._model.eval().to(settings.device)
        except Exception:
            raise RuntimeError("Local reranker weights could not be loaded") from None

    def score(self, query: str, documents: list[str]) -> list[float]:
        scores: list[float] = []
        with self._torch.inference_mode():
            for offset in range(0, len(documents), self._settings.batch_size):
                pairs = [[query, text] for text in documents[
                    offset:offset + self._settings.batch_size
                ]]
                inputs = self._tokenizer(
                    pairs, padding=True, truncation=True,
                    max_length=self._settings.max_length, return_tensors="pt",
                ).to(self._settings.device)
                logits = self._model(**inputs, return_dict=True).logits.view(-1).float()
                scores.extend(self._torch.sigmoid(logits).cpu().tolist())
        return scores


def _read_token(settings: Settings) -> bytes:
    try:
        # Require restrictive owner-only permissions where POSIX bits are available.
        token_stat = settings.token_file.stat()
        if not stat.S_ISREG(token_stat.st_mode) or stat.S_IMODE(token_stat.st_mode) & 0o077:
            raise ValueError("Unsafe secret file")
        token = settings.token_file.read_bytes().strip()
        if not 32 <= len(token) <= 512 or any(value < 33 or value > 126 for value in token):
            raise ValueError("Invalid secret")
        return token
    except (OSError, ValueError):
        raise RuntimeError("Local reranker service secret is unavailable or unsafe") from None


def _error(code: str, status_code: int) -> JSONResponse:
    return JSONResponse(status_code=status_code, content={"error": code})


def create_app(
    settings: Settings | None = None,
    scorer_factory: Callable[[Settings], Scorer] = TransformersScorer,
) -> FastAPI:
    @asynccontextmanager
    async def lifespan(application: FastAPI):
        config = settings or Settings.from_env()
        try:
            config.validate()
        except ValueError:
            raise RuntimeError("Local reranker configuration is invalid") from None
        application.state.token = _read_token(config)
        application.state.scorer = scorer_factory(config)
        application.state.config = config
        application.state.lock = threading.Lock()
        application.state.executor = ThreadPoolExecutor(max_workers=1, thread_name_prefix="rerank")
        try:
            yield
        finally:
            application.state.executor.shutdown(wait=True, cancel_futures=True)

    application = FastAPI(
        title="Private local reranker", lifespan=lifespan,
        docs_url=None, redoc_url=None, openapi_url=None,
    )

    @application.middleware("http")
    async def private_bounded_requests(request: Request, call_next):
        if request.url.path == "/health" and request.method == "GET":
            return await call_next(request)
        provided = request.headers.get("X-Rerank-Token", "").encode("utf-8")
        if not hmac.compare_digest(provided, application.state.token):
            return _error("unauthorized", 401)
        length = request.headers.get("Content-Length")
        if length is not None:
            try:
                if int(length) < 0:
                    return _error("invalid_request", 400)
                if int(length) > MAX_REQUEST_BYTES:
                    return _error("request_too_large", 413)
            except ValueError:
                return _error("invalid_request", 400)
        chunks = []
        size = 0
        async for chunk in request.stream():
            size += len(chunk)
            if size > MAX_REQUEST_BYTES:
                return _error("request_too_large", 413)
            chunks.append(chunk)
        # Starlette's cached request replays this bounded body to the JSON parser.
        request._body = b"".join(chunks)
        return await call_next(request)

    @application.exception_handler(RequestValidationError)
    async def invalid_request(_request, _error):
        # Pydantic's normal details contain submitted text; never echo it here.
        return JSONResponse(status_code=422, content={"error": "invalid_request"})

    @application.get("/health")
    async def health():
        return {"status": "UP", "model": MODEL_NAME, "device": application.state.config.device}

    @application.post("/v1/rerank")
    async def rerank(payload: RerankRequest):
        lock = application.state.lock
        if not lock.acquire(blocking=False):
            return _error("reranker_busy", 503)
        try:
            future = application.state.executor.submit(
                application.state.scorer.score,
                payload.query, [candidate.text for candidate in payload.documents],
            )
        except Exception:
            lock.release()
            return _error("reranker_unavailable", 503)
        # Release only when the actual worker exits, not when a disconnected caller
        # cancels its HTTP task. Otherwise a timed-out request could overlap inference.
        future.add_done_callback(lambda _finished: lock.release())
        try:
            wrapped = asyncio.wrap_future(future)
            # If a caller disconnects, consume a later worker exception as well;
            # an unobserved Future would otherwise log provider exception text.
            wrapped.add_done_callback(lambda done: None if done.cancelled() else done.exception())
            scores = await asyncio.shield(wrapped)
            if len(scores) != len(payload.documents):
                return _error("invalid_model_result", 503)
            if any(not math.isfinite(score) or not 0 <= score <= 1 for score in scores):
                return _error("invalid_model_result", 503)
            ranked = sorted(zip(payload.documents, scores), key=lambda pair: pair[1], reverse=True)
            return {"results": [
                {"id": document.id, "score": score} for document, score in ranked[:payload.topN]
            ]}
        except Exception:
            return _error("reranker_unavailable", 503)

    return application


app = create_app()
