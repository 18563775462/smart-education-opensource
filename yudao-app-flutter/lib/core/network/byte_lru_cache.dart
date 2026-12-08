import 'dart:collection';
import 'dart:typed_data';

/// 受保护资源（树洞图片、附件）的字节级 LRU 缓存。
///
/// 这类资源走带鉴权的二进制下载，系统图片缓存无法复用；页面来回切换时
/// 反复下载既费流量也拖慢渲染。这里按条目数和总字节数双重上限控制内存。
class ByteLruCache {
  ByteLruCache({this.maxEntries = 40, this.maxBytes = 32 * 1024 * 1024});

  final int maxEntries;
  final int maxBytes;

  final LinkedHashMap<String, Uint8List> _entries =
      LinkedHashMap<String, Uint8List>();
  int _bytes = 0;

  int get length => _entries.length;

  int get byteSize => _bytes;

  Uint8List? get(String key) {
    final value = _entries.remove(key);
    if (value != null) _entries[key] = value; // 命中后移到队尾
    return value;
  }

  void put(String key, Uint8List value) {
    if (value.length > maxBytes) return;
    final previous = _entries.remove(key);
    if (previous != null) _bytes -= previous.length;
    _entries[key] = value;
    _bytes += value.length;
    while (_entries.length > maxEntries || _bytes > maxBytes) {
      final oldestKey = _entries.keys.first;
      final removed = _entries.remove(oldestKey);
      if (removed != null) _bytes -= removed.length;
    }
  }

  void clear() {
    _entries.clear();
    _bytes = 0;
  }
}

/// 全局缓存实例，供各业务服务复用。
///
/// 隔离约定：受保护媒体属于敏感数据，缓存键必须带账号维度，
/// 且退出登录或会话失效时必须调用 [ByteLruCache.clear]，
/// 否则换账号后可能命中上一位用户的图片（越权读取）。
final ByteLruCache protectedMediaCache = ByteLruCache();

/// 受保护媒体缓存的账号前缀。
///
/// 由登录/恢复会话流程写入，退出登录时清空。缓存键统一走
/// [protectedMediaKey] 拼接，确保不同租户/用户之间不会互相命中。
String _protectedMediaOwner = '';

/// 设置当前缓存归属账号（`tenantId.userId` 形式）。
///
/// 传入空串表示当前无登录态；归属变化时会先清空已有缓存，
/// 避免旧账号的字节残留。
void setProtectedMediaOwner(String owner) {
  if (_protectedMediaOwner == owner) return;
  _protectedMediaOwner = owner;
  protectedMediaCache.clear();
}

/// 当前缓存归属账号，便于测试与诊断。
String get protectedMediaOwner => _protectedMediaOwner;

/// 拼接带账号维度的受保护媒体缓存键。
String protectedMediaKey(String scope) =>
    _protectedMediaOwner.isEmpty ? scope : '$_protectedMediaOwner:$scope';

