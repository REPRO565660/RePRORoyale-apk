import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math';
import 'dart:typed_data';

import 'package:crypto/crypto.dart';

/// Отпечаток сертификата SHA-256 в виде AA:BB:CC...
String fingerprintOf(List<int> der) {
  final h = sha256.convert(der).toString().toUpperCase();
  final parts = <String>[];
  for (var i = 0; i < h.length; i += 2) {
    parts.add(h.substring(i, i + 2));
  }
  return parts.join(':');
}

class ApiError implements Exception {
  final String message;
  final int? code;
  ApiError(this.message, [this.code]);
  @override
  String toString() => message;
}

class Cam {
  final int id;
  final String name;
  final String group;
  Cam(this.id, this.name, this.group);
  factory Cam.fromJson(Map<String, dynamic> j) =>
      Cam(j['id'] as int, (j['name'] ?? '').toString(), (j['group'] ?? '').toString());
}

class Found {
  final String host;
  final int port;
  final bool https;
  Found(this.host, this.port, this.https);
}

class Api {
  final String host;
  final int port;
  final bool https;
  final String? pinned;
  String token = '';
  String userName = '';
  String role = '';
  String roleName = '';
  List<String> perms = <String>[];

  Api(this.host, this.port, this.https, this.pinned);

  bool can(String p) => perms.contains(p);

  static Future<bool> _open1(String host, int port) async {
    try {
      final s = await Socket.connect(host, port, timeout: const Duration(milliseconds: 700));
      s.destroy();
      return true;
    } catch (_) {
      return false;
    }
  }

  /// Спрашиваем адрес, отвечает ли там наша программа (/api/ping). Сертификат здесь не проверяется: ничего секретного не передаётся.
  static Future<Found?> _ping(String host, int port) async {
    for (final https in <bool>[true, false]) {
      final c = HttpClient();
      c.connectionTimeout = const Duration(seconds: 3);
      c.badCertificateCallback = (X509Certificate cert, String h, int p) => true;
      try {
        final req = await c.getUrl(Uri(scheme: https ? 'https' : 'http', host: host, port: port, path: '/api/ping'));
        final r = await req.close().timeout(const Duration(seconds: 4));
        final text = await r.transform(utf8.decoder).join();
        if (r.statusCode == 200 && text.contains('Smart Shop CCTV Pro')) {
          return Found(host, port, https);
        }
      } catch (_) {
        // пробуем другой вариант
      } finally {
        c.close(force: true);
      }
    }
    return null;
  }

  /// Ищет сервер в Wi-Fi сети телефона: перебирает адреса вида 192.168.X.1-254 на порту 8443.
  static Future<List<Found>> discover({int port = 8443}) async {
    final prefixes = <String>{};
    for (final ni in await NetworkInterface.list(type: InternetAddressType.IPv4)) {
      for (final a in ni.addresses) {
        if (!a.isLoopback) {
          prefixes.add(a.address.substring(0, a.address.lastIndexOf('.')));
        }
      }
    }
    final targets = <String>[];
    for (final p in prefixes) {
      for (var i = 1; i <= 254; i++) {
        targets.add('$p.$i');
      }
    }
    final open = <String>[];
    for (var i = 0; i < targets.length; i += 64) {
      final batch = targets.sublist(i, min(i + 64, targets.length));
      final res = await Future.wait(batch.map((h) => _open1(h, port)));
      for (var k = 0; k < batch.length; k++) {
        if (res[k]) open.add(batch[k]);
      }
    }
    final out = <Found>[];
    for (final h in open) {
      final f = await _ping(h, port);
      if (f != null) out.add(f);
    }
    return out;
  }

  /// Сертификат сервера нужен один раз: чтобы показать отпечаток и запомнить его.
  static Future<String> fetchFingerprint(String host, int port) async {
    final s = await SecureSocket.connect(host, port,
        onBadCertificate: (_) => true, timeout: const Duration(seconds: 8));
    final der = s.peerCertificate?.der;
    s.destroy();
    if (der == null) {
      throw ApiError('Сервер не прислал сертификат');
    }
    return fingerprintOf(der);
  }

  HttpClient _client() {
    final c = HttpClient();
    c.connectionTimeout = const Duration(seconds: 8);
    if (https) {
      // Принимаем только тот сертификат, отпечаток которого вы подтвердили.
      c.badCertificateCallback =
          (X509Certificate cert, String h, int p) => pinned != null && fingerprintOf(cert.der) == pinned;
    }
    return c;
  }

  Uri _uri(String path, [Map<String, String>? q]) =>
      Uri(scheme: https ? 'https' : 'http', host: host, port: port, path: path, queryParameters: q);

  Future<HttpClientResponse> _open(HttpClient c, String method, String path,
      {Map<String, String>? q, Object? body}) async {
    final req = await c.openUrl(method, _uri(path, q));
    if (token.isNotEmpty) {
      req.headers.set('Authorization', 'Bearer $token');
    }
    if (body != null) {
      req.headers.contentType = ContentType.json;
      req.write(jsonEncode(body));
    }
    return req.close();
  }

  Future<String> _errorText(HttpClientResponse r) async {
    try {
      final text = await r.transform(utf8.decoder).join();
      final j = jsonDecode(text);
      if (j is Map && j['detail'] != null) {
        return j['detail'].toString();
      }
    } catch (_) {}
    return 'Ошибка сервера (${r.statusCode})';
  }

  Future<dynamic> _json(String method, String path, {Map<String, String>? q, Object? body}) async {
    final c = _client();
    try {
      final r = await _open(c, method, path, q: q, body: body).timeout(const Duration(seconds: 20));
      if (r.statusCode >= 400) {
        throw ApiError(await _errorText(r), r.statusCode);
      }
      final text = await r.transform(utf8.decoder).join();
      return jsonDecode(text);
    } on SocketException {
      throw ApiError('Нет связи с сервером. Проверьте Wi-Fi и адрес.');
    } on TimeoutException {
      throw ApiError('Сервер не отвечает');
    } on HandshakeException {
      throw ApiError('Сертификат сервера не совпадает с подтверждённым отпечатком');
    } finally {
      c.close(force: true);
    }
  }

  Future<void> login(String name, String password) async {
    final j = await _json('POST', '/api/login', body: {'name': name, 'password': password}) as Map<String, dynamic>;
    token = j['token'].toString();
    userName = j['name'].toString();
    role = j['role'].toString();
    roleName = (j['role_name'] ?? '').toString();
    perms = (j['perms'] as List).map((e) => e.toString()).toList();
  }

  Future<List<Cam>> cameras() async {
    final j = await _json('GET', '/api/cameras') as List;
    return j.map((e) => Cam.fromJson(e as Map<String, dynamic>)).toList();
  }

  Future<List<Map<String, dynamic>>> scenarios() async {
    final j = await _json('GET', '/api/scenarios') as List;
    return j.map((e) => Map<String, dynamic>.from(e as Map)).toList();
  }

  Future<List<Map<String, dynamic>>> archive(int cam, String day) async {
    final j = await _json('GET', '/api/archive', q: {'cam': '$cam', 'day': day}) as List;
    return j.map((e) => Map<String, dynamic>.from(e as Map)).toList();
  }

  Future<List<Map<String, dynamic>>> events({String day = '', String kind = ''}) async {
    final j = await _json('GET', '/api/events', q: {'day': day, 'kind': kind, 'limit': '200'}) as List;
    return j.map((e) => Map<String, dynamic>.from(e as Map)).toList();
  }

  Future<Uint8List> snapshot(int cam) async {
    final c = _client();
    try {
      final r = await _open(c, 'GET', '/api/cameras/$cam/snapshot.jpg').timeout(const Duration(seconds: 25));
      if (r.statusCode != 200) {
        throw ApiError(await _errorText(r), r.statusCode);
      }
      final b = BytesBuilder(copy: false);
      await for (final ch in r) {
        b.add(ch);
      }
      return b.takeBytes();
    } on SocketException {
      throw ApiError('Нет связи с сервером');
    } on TimeoutException {
      throw ApiError('Камера не отвечает');
    } finally {
      c.close(force: true);
    }
  }

  Future<void> download(String path, File f, void Function(double)? onProgress) async {
    final c = _client();
    try {
      final r = await _open(c, 'GET', path);
      if (r.statusCode != 200) {
        throw ApiError(await _errorText(r), r.statusCode);
      }
      final total = r.contentLength;
      var got = 0;
      final sink = f.openWrite();
      await for (final ch in r) {
        sink.add(ch);
        got += ch.length;
        if (onProgress != null && total > 0) {
          onProgress(got / total);
        }
      }
      await sink.close();
    } on SocketException {
      throw ApiError('Нет связи с сервером');
    } finally {
      c.close(force: true);
    }
  }

  static int _find(List<int> buf, int a, int b, int from) {
    for (var i = from; i + 1 < buf.length; i++) {
      if (buf[i] == a && buf[i + 1] == b) {
        return i;
      }
    }
    return -1;
  }

  /// Живое видео: поток кадров JPEG (MJPEG).
  Stream<Uint8List> mjpeg(int cam, {int fps = 5}) async* {
    final c = _client();
    try {
      final r = await _open(c, 'GET', '/api/cameras/$cam/stream.mjpg', q: {'fps': '$fps'});
      if (r.statusCode != 200) {
        throw ApiError(await _errorText(r), r.statusCode);
      }
      final buf = <int>[];
      await for (final chunk in r) {
        buf.addAll(chunk);
        while (true) {
          final s = _find(buf, 0xFF, 0xD8, 0);
          if (s < 0) {
            if (buf.length > 1) {
              buf.removeRange(0, buf.length - 1);
            }
            break;
          }
          final e = _find(buf, 0xFF, 0xD9, s + 2);
          if (e < 0) {
            if (s > 0) {
              buf.removeRange(0, s);
            }
            break;
          }
          yield Uint8List.fromList(buf.sublist(s, e + 2));
          buf.removeRange(0, e + 2);
        }
      }
    } on SocketException {
      throw ApiError('Связь с сервером потеряна');
    } finally {
      c.close(force: true);
    }
  }
}
