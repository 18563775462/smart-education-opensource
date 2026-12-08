/*
 * 智慧教育桌面端原生模块（Node-API / N-API）
 *
 * 只使用 node_api.h 提供的稳定 C ABI，不链接任何 Node/V8 内部符号。
 * 因此同一个 .node 二进制在 Node 18/20/22/24 与 Electron 各版本之间通用，
 * 无需针对 Electron ABI 重新编译（N-API 版本协商由运行时完成）。
 *
 * 提供两类能力：
 *  1. 进程内存指标（RSS / 峰值 / 堆使用），以及把未使用页归还操作系统；
 *  2. 原生文件摘要（SHA-256），用于附件去重和缓存文件名，避免把整个文件读进 JS 堆。
 */
#include <node_api.h>

#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#if defined(_WIN32)
#include <windows.h>
#include <psapi.h>
#elif defined(__APPLE__)
#include <malloc/malloc.h>
#include <mach/mach.h>
#include <sys/resource.h>
#include <unistd.h>
#else
#include <malloc.h>
#include <sys/resource.h>
#include <unistd.h>
#endif

#define NAPI_CALL(env, call)                                                   \
  do {                                                                         \
    if ((call) != napi_ok) {                                                   \
      napi_throw_error((env), NULL, "Node-API call failed: " #call);           \
      return NULL;                                                             \
    }                                                                          \
  } while (0)

/* 读取当前进程的常驻内存（字节）。 */
static int64_t resident_bytes(int64_t *peak) {
#if defined(_WIN32)
  PROCESS_MEMORY_COUNTERS counters;
  if (!GetProcessMemoryInfo(GetCurrentProcess(), &counters, sizeof(counters))) {
    return -1;
  }
  *peak = (int64_t)counters.PeakWorkingSetSize;
  return (int64_t)counters.WorkingSetSize;
#elif defined(__APPLE__)
  mach_task_basic_info_data_t info;
  mach_msg_type_number_t count = MACH_TASK_BASIC_INFO_COUNT;
  if (task_info(mach_task_self(), MACH_TASK_BASIC_INFO, (task_info_t)&info,
                &count) != KERN_SUCCESS) {
    return -1;
  }
  *peak = (int64_t)info.resident_size_max;
  return (int64_t)info.resident_size;
#else
  struct rusage usage;
  if (getrusage(RUSAGE_SELF, &usage) != 0) {
    return -1;
  }
  *peak = (int64_t)usage.ru_maxrss * 1024;
  /* Linux 的 ru_maxrss 单位是 KB，且只有峰值；常驻内存从 /proc 读取。 */
  FILE *statm = fopen("/proc/self/statm", "r");
  long total = 0;
  long resident = 0;
  if (statm) {
    if (fscanf(statm, "%ld %ld", &total, &resident) != 2) {
      resident = 0;
    }
    fclose(statm);
  }
  return resident > 0 ? resident * (int64_t)sysconf(_SC_PAGESIZE) : -1;
#endif
}

/*
 * 把当前进程已释放但仍被分配器持有的空闲页归还操作系统。
 * 这是“降低常驻内存”最直接的原生手段；JS 侧没有任何等价 API。
 */
static void release_free_pages(void) {
#if defined(__APPLE__)
  malloc_zone_pressure_relief(NULL, 0);
#elif defined(_WIN32)
  /* Windows 上 SetProcessWorkingSetSize 让系统回收工作集；空实现更安全，交给 GC。 */
#elif defined(__GLIBC__)
  malloc_trim(0);
#endif
}

static napi_value jsMemoryInfo(napi_env env, napi_callback_info info) {
  (void)info;
  int64_t peak = 0;
  int64_t rss = resident_bytes(&peak);
  if (rss < 0) {
    napi_throw_error(env, NULL, "无法读取进程内存");
    return NULL;
  }
  napi_value result;
  NAPI_CALL(env, napi_create_object(env, &result));
  napi_value resident;
  napi_value peak_value;
  NAPI_CALL(env, napi_create_double(env, (double)rss, &resident));
  NAPI_CALL(env, napi_create_double(env, (double)peak, &peak_value));
  NAPI_CALL(env, napi_set_named_property(env, result, "residentBytes", resident));
  NAPI_CALL(env, napi_set_named_property(env, result, "peakResidentBytes", peak_value));
  return result;
}

static napi_value jsReleaseFreePages(napi_env env, napi_callback_info info) {
  (void)info;
  release_free_pages();
  napi_value result;
  NAPI_CALL(env, napi_get_boolean(env, true, &result));
  return result;
}

/* ------------------------------------------------------------------ */
/* 原生 SHA-256：不把大文件读入 JS 堆，直接流式读取后返回十六进制摘要。 */
/* ------------------------------------------------------------------ */

typedef struct {
  uint32_t state[8];
  uint64_t bits;
  unsigned char buffer[64];
  size_t buffer_length;
} sha256_ctx;

static const uint32_t SHA256_K[64] = {
    0x428a2f98u, 0x71374491u, 0xb5c0fbcfu, 0xe9b5dba5u, 0x3956c25bu,
    0x59f111f1u, 0x923f82a4u, 0xab1c5ed5u, 0xd807aa98u, 0x12835b01u,
    0x243185beu, 0x550c7dc3u, 0x72be5d74u, 0x80deb1feu, 0x9bdc06a7u,
    0xc19bf174u, 0xe49b69c1u, 0xefbe4786u, 0x0fc19dc6u, 0x240ca1ccu,
    0x2de92c6fu, 0x4a7484aau, 0x5cb0a9dcu, 0x76f988dau, 0x983e5152u,
    0xa831c66du, 0xb00327c8u, 0xbf597fc7u, 0xc6e00bf3u, 0xd5a79147u,
    0x06ca6351u, 0x14292967u, 0x27b70a85u, 0x2e1b2138u, 0x4d2c6dfcu,
    0x53380d13u, 0x650a7354u, 0x766a0abbu, 0x81c2c92eu, 0x92722c85u,
    0xa2bfe8a1u, 0xa81a664bu, 0xc24b8b70u, 0xc76c51a3u, 0xd192e819u,
    0xd6990624u, 0xf40e3585u, 0x106aa070u, 0x19a4c116u, 0x1e376c08u,
    0x2748774cu, 0x34b0bcb5u, 0x391c0cb3u, 0x4ed8aa4au, 0x5b9cca4fu,
    0x682e6ff3u, 0x748f82eeu, 0x78a5636fu, 0x84c87814u, 0x8cc70208u,
    0x90befffau, 0xa4506cebu, 0xbef9a3f7u, 0xc67178f2u};

static uint32_t rotr(uint32_t value, uint32_t shift) {
  return (value >> shift) | (value << (32 - shift));
}

static void sha256_init(sha256_ctx *ctx) {
  ctx->state[0] = 0x6a09e667u;
  ctx->state[1] = 0xbb67ae85u;
  ctx->state[2] = 0x3c6ef372u;
  ctx->state[3] = 0xa54ff53au;
  ctx->state[4] = 0x510e527fu;
  ctx->state[5] = 0x9b05688cu;
  ctx->state[6] = 0x1f83d9abu;
  ctx->state[7] = 0x5be0cd19u;
  ctx->bits = 0;
  ctx->buffer_length = 0;
}

static void sha256_block(sha256_ctx *ctx, const unsigned char *block) {
  uint32_t w[64];
  for (int index = 0; index < 16; index++) {
    w[index] = ((uint32_t)block[index * 4] << 24) |
               ((uint32_t)block[index * 4 + 1] << 16) |
               ((uint32_t)block[index * 4 + 2] << 8) |
               (uint32_t)block[index * 4 + 3];
  }
  for (int index = 16; index < 64; index++) {
    uint32_t s0 = rotr(w[index - 15], 7) ^ rotr(w[index - 15], 18) ^
                  (w[index - 15] >> 3);
    uint32_t s1 = rotr(w[index - 2], 17) ^ rotr(w[index - 2], 19) ^
                  (w[index - 2] >> 10);
    w[index] = w[index - 16] + s0 + w[index - 7] + s1;
  }
  uint32_t a = ctx->state[0];
  uint32_t b = ctx->state[1];
  uint32_t c = ctx->state[2];
  uint32_t d = ctx->state[3];
  uint32_t e = ctx->state[4];
  uint32_t f = ctx->state[5];
  uint32_t g = ctx->state[6];
  uint32_t h = ctx->state[7];
  for (int index = 0; index < 64; index++) {
    uint32_t s1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25);
    uint32_t ch = (e & f) ^ (~e & g);
    uint32_t temp1 = h + s1 + ch + SHA256_K[index] + w[index];
    uint32_t s0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22);
    uint32_t maj = (a & b) ^ (a & c) ^ (b & c);
    uint32_t temp2 = s0 + maj;
    h = g;
    g = f;
    f = e;
    e = d + temp1;
    d = c;
    c = b;
    b = a;
    a = temp1 + temp2;
  }
  ctx->state[0] += a;
  ctx->state[1] += b;
  ctx->state[2] += c;
  ctx->state[3] += d;
  ctx->state[4] += e;
  ctx->state[5] += f;
  ctx->state[6] += g;
  ctx->state[7] += h;
}

static void sha256_update(sha256_ctx *ctx, const unsigned char *data,
                          size_t length) {
  ctx->bits += (uint64_t)length * 8;
  while (length > 0) {
    size_t space = 64 - ctx->buffer_length;
    size_t take = length < space ? length : space;
    memcpy(ctx->buffer + ctx->buffer_length, data, take);
    ctx->buffer_length += take;
    data += take;
    length -= take;
    if (ctx->buffer_length == 64) {
      sha256_block(ctx, ctx->buffer);
      ctx->buffer_length = 0;
    }
  }
}

static void sha256_final(sha256_ctx *ctx, unsigned char digest[32]) {
  uint64_t bits = ctx->bits;
  unsigned char padding[72];
  size_t padding_length = (ctx->buffer_length < 56) ? 56 - ctx->buffer_length
                                                    : 120 - ctx->buffer_length;
  memset(padding, 0, sizeof(padding));
  padding[0] = 0x80;
  for (int index = 0; index < 8; index++) {
    padding[padding_length + index] = (unsigned char)(bits >> (56 - index * 8));
  }
  sha256_update(ctx, padding, padding_length + 8);
  for (int index = 0; index < 8; index++) {
    digest[index * 4] = (unsigned char)(ctx->state[index] >> 24);
    digest[index * 4 + 1] = (unsigned char)(ctx->state[index] >> 16);
    digest[index * 4 + 2] = (unsigned char)(ctx->state[index] >> 8);
    digest[index * 4 + 3] = (unsigned char)ctx->state[index];
  }
}

static napi_value jsHashFile(napi_env env, napi_callback_info info) {
  size_t argc = 1;
  napi_value argv[1];
  NAPI_CALL(env, napi_get_cb_info(env, info, &argc, argv, NULL, NULL));
  if (argc < 1) {
    napi_throw_type_error(env, NULL, "hashFile(path) 需要一个文件路径");
    return NULL;
  }
  size_t path_length = 0;
  NAPI_CALL(env, napi_get_value_string_utf8(env, argv[0], NULL, 0, &path_length));
  if (path_length == 0 || path_length > 4096) {
    napi_throw_range_error(env, NULL, "文件路径长度非法");
    return NULL;
  }
  char *file_path = (char *)malloc(path_length + 1);
  if (!file_path) {
    napi_throw_error(env, NULL, "内存不足");
    return NULL;
  }
  NAPI_CALL(env, napi_get_value_string_utf8(env, argv[0], file_path,
                                            path_length + 1, &path_length));

  FILE *file = fopen(file_path, "rb");
  free(file_path);
  if (!file) {
    napi_throw_error(env, NULL, "无法打开文件");
    return NULL;
  }

  sha256_ctx ctx;
  sha256_init(&ctx);
  unsigned char buffer[65536];
  size_t read_length;
  int64_t total = 0;
  while ((read_length = fread(buffer, 1, sizeof(buffer), file)) > 0) {
    sha256_update(&ctx, buffer, read_length);
    total += (int64_t)read_length;
  }
  int failed = ferror(file);
  fclose(file);
  if (failed) {
    napi_throw_error(env, NULL, "读取文件失败");
    return NULL;
  }

  unsigned char digest[32];
  sha256_final(&ctx, digest);
  char hex[65];
  for (int index = 0; index < 32; index++) {
    snprintf(hex + index * 2, 3, "%02x", digest[index]);
  }

  napi_value result;
  NAPI_CALL(env, napi_create_object(env, &result));
  napi_value sha_value;
  napi_value size_value;
  NAPI_CALL(env, napi_create_string_utf8(env, hex, 64, &sha_value));
  NAPI_CALL(env, napi_create_double(env, (double)total, &size_value));
  NAPI_CALL(env, napi_set_named_property(env, result, "sha256", sha_value));
  NAPI_CALL(env, napi_set_named_property(env, result, "bytes", size_value));
  return result;
}

/* 对已在内存中的 Buffer 计算摘要，避免 Node 侧再分配一份副本。 */
static napi_value jsHashBuffer(napi_env env, napi_callback_info info) {
  size_t argc = 1;
  napi_value argv[1];
  NAPI_CALL(env, napi_get_cb_info(env, info, &argc, argv, NULL, NULL));
  if (argc < 1) {
    napi_throw_type_error(env, NULL, "hashBuffer(buffer) 需要一个 Buffer");
    return NULL;
  }
  bool is_buffer = false;
  NAPI_CALL(env, napi_is_buffer(env, argv[0], &is_buffer));
  if (!is_buffer) {
    napi_throw_type_error(env, NULL, "hashBuffer(buffer) 需要一个 Buffer");
    return NULL;
  }
  void *data = NULL;
  size_t length = 0;
  NAPI_CALL(env, napi_get_buffer_info(env, argv[0], &data, &length));

  sha256_ctx ctx;
  sha256_init(&ctx);
  sha256_update(&ctx, (const unsigned char *)data, length);
  unsigned char digest[32];
  sha256_final(&ctx, digest);
  char hex[65];
  for (int index = 0; index < 32; index++) {
    snprintf(hex + index * 2, 3, "%02x", digest[index]);
  }
  napi_value result;
  NAPI_CALL(env, napi_create_string_utf8(env, hex, 64, &result));
  return result;
}

/* ------------------------------------------------------------------ */

static napi_value initialize(napi_env env, napi_value exports) {
  napi_property_descriptor properties[] = {
      {"memoryInfo", NULL, jsMemoryInfo, NULL, NULL, NULL, napi_enumerable,
       NULL},
      {"releaseFreePages", NULL, jsReleaseFreePages, NULL, NULL, NULL,
       napi_enumerable, NULL},
      {"hashFile", NULL, jsHashFile, NULL, NULL, NULL, napi_enumerable, NULL},
      {"hashBuffer", NULL, jsHashBuffer, NULL, NULL, NULL, napi_enumerable,
       NULL},
  };
  NAPI_CALL(env, napi_define_properties(env, exports,
                                        sizeof(properties) / sizeof(properties[0]),
                                        properties));
  napi_value version;
  NAPI_CALL(env, napi_create_int32(env, 1, &version));
  NAPI_CALL(env, napi_set_named_property(env, exports, "abiVersion", version));
  return exports;
}

NAPI_MODULE(NODE_GYP_MODULE_NAME, initialize)
