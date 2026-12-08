"""Explicit, synthetic-only OCR smoke test. No school data or grades are accessed."""

import argparse
import asyncio
import json
from pathlib import Path
import sys

root = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(root / 'agent-v2/src'))

from education_agent_v2.config import Settings  # noqa: E402
from education_agent_v2.grading.tencent import ProviderError, TencentGradingProvider  # noqa: E402
from education_agent_v2.grading.worker import load_worker_secrets  # noqa: E402
from education_agent_v2.ocr import OCRAttachment, PaddleOCRService  # noqa: E402


async def run(provider_name, timeout):
    from PIL import Image, ImageDraw, ImageFont
    output = root / 'outputs/education-grading-20261106'
    output.mkdir(parents=True, exist_ok=True)
    picture = output / 'synthetic-paper.png'
    image = Image.new('RGB', (1000, 1400), 'white')
    font_file = Path('/System/Library/Fonts/Supplemental/Arial.ttf')
    font = ImageFont.truetype(str(font_file), 48) if font_file.exists() else ImageFont.load_default(size=48)
    draw = ImageDraw.Draw(image)
    draw.text((60, 70), 'Synthetic test - no student data', fill='black', font=font)
    draw.text((60, 240), '1. Calculate: 2 + 3 = ?', fill='black', font=font)
    draw.text((60, 350), 'Student answer: 5', fill='black', font=font)
    image.save(picture)
    settings = load_worker_secrets(Settings(_env_file=root / 'agent-v2/.env'))
    report = {'provider': provider_name, 'syntheticOnly': True, 'businessWrites': 0}
    provider = None
    try:
        async with asyncio.timeout(timeout):
            if provider_name == 'paddle':
                results = await PaddleOCRService(settings).recognize([
                    OCRAttachment(1, picture.name, 'image/png', 'file', '', picture.read_bytes())])
                report.update(success=True, resultCount=len(results),
                              recognizedCharacters=sum(len(r.text) for r in results),
                              containsSyntheticAnswer=any('5' in r.text for r in results))
            else:
                state_file = output / 'tencent-smoke-state.json'
                state = json.loads(state_file.read_text()) if state_file.exists() else {}

                async def persist(value):
                    state_file.write_text(json.dumps(value))
                    state_file.chmod(0o600)

                provider = TencentGradingProvider(settings)
                results = await provider.recognize([({'id': 1}, picture.read_bytes())], state, persist)
                report.update(success=True, resultCount=len(results),
                              snippetCount=sum(len(r['snippets']) for r in results),
                              coordinateCount=sum(len(s['regions']) for r in results for s in r['snippets']))
    except ProviderError as exc:
        report.update(success=False, code=exc.code, providerCode=exc.provider_code)
    except Exception as exc:
        report.update(success=False, code=type(exc).__name__)
    finally:
        if provider:
            await provider.close()
    (output / f'{provider_name}-provider-smoke.json').write_text(json.dumps(report, ensure_ascii=False, indent=2))
    print(json.dumps(report, ensure_ascii=False))
    return report['success']


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--provider', choices=['paddle', 'tencent'], required=True)
    parser.add_argument('--timeout', type=int, default=180, choices=range(10, 601), metavar='10..600')
    args = parser.parse_args()
    sys.exit(0 if asyncio.run(run(args.provider, args.timeout)) else 1)
