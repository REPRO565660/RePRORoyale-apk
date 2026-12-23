import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math';

import 'package:flutter/material.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:media_kit/media_kit.dart';
import 'package:media_kit_video/media_kit_video.dart';

import 'main.dart' show kTeal, kAuthor, kVersion, toast;

// Режим без компьютера: телефон подключается к камерам напрямую по RTSP.

class Brand {
  final String name;
  final int port;
  final String path;
  const Brand(this.name, this.port, this.path);
}

// Пути взяты из общих инструкций производителей. Если видео нет, проверьте путь в инструкции к камере.
const List<Brand> kBrands = <Brand>[
  Brand('Другая камера', 554, '/'),
  Brand('Hikvision', 554, '/Streaming/Channels/101'),
  Brand('Dahua / Imou', 554, '/cam/realmonitor?channel=1&subtype=0'),
  Brand('Reolink', 554, '/h264Preview_01_main'),
  Brand('TP-Link Tapo', 554, '/stream1'),
  Brand('EZVIZ', 554, '/h264/ch1/main/av_stream'),
  Brand('Uniview', 554, '/media/video1'),
  Brand('Xiaomi (прошивка с RTSP)', 8554, '/unicast'),
];

class LCam {
  String id;
  String name;
  String ip;
  int port;
  String user;
  String pass;
  String path;
  LCam(this.id, this.name, this.ip, this.port, this.user, this.pass, this.path);

  String get url {
    final auth = user.isEmpty ? '' : '${Uri.encodeComponent(user)}:${Uri.encodeComponent(pass)}@';
    final p = path.startsWith('/') ? path : '/$path';
    return 'rtsp://$auth$ip:$port$p';
  }

  Map<String, dynamic> toJson() => {'id': id, 'name': name, 'ip': ip, 'port': port, 'user': user, 'pass': pass, 'path': path};

  factory LCam.fromJson(Map<String, dynamic> j) => LCam(
        j['id'].toString(),
        j['name'].toString(),
        j['ip'].toString(),
        (j['port'] as num).toInt(),
        (j['user'] ?? '').toString(),
        (j['pass'] ?? '').toString(),
        (j['path'] ?? '/').toString(),
      );
}

/// Камеры хранятся в защищённом хранилище Android (ключ в Keystore).
class LStore {
  static const FlutterSecureStorage _s = FlutterSecureStorage(aOptions: AndroidOptions(encryptedSharedPreferences: true));

  static Future<List<LCam>> load() async {
    try {
      final t = await _s.read(key: 'lcams');
      if (t == null) return <LCam>[];
      return (jsonDecode(t) as List).map((e) => LCam.fromJson(Map<String, dynamic>.from(e as Map))).toList();
    } catch (_) {
      return <LCam>[];
    }
  }

  static Future<void> save(List<LCam> list) async {
    await _s.write(key: 'lcams', value: jsonEncode(list.map((c) => c.toJson()).toList()));
  }
}

Future<bool> _probe(String host, int port) async {
  try {
    final s = await Socket.connect(host, port, timeout: const Duration(milliseconds: 700));
    s.destroy();
    return true;
  } catch (_) {
    return false;
  }
}

/// Ищет в Wi-Fi сети устройства с открытым портом RTSP.
Future<List<String>> scanCameras({int port = 554}) async {
  final prefixes = <String>{};
  for (final ni in await NetworkInterface.list(type: InternetAddressType.IPv4)) {
    for (final a in ni.addresses) {
      if (!a.isLoopback) prefixes.add(a.address.substring(0, a.address.lastIndexOf('.')));
    }
  }
  final targets = <String>[];
  for (final p in prefixes) {
    for (var i = 1; i <= 254; i++) {
      targets.add('$p.$i');
    }
  }
  final out = <String>[];
  for (var i = 0; i < targets.length; i += 64) {
    final batch = targets.sublist(i, min(i + 64, targets.length));
    final res = await Future.wait(batch.map((h) => _probe(h, port)));
    for (var k = 0; k < batch.length; k++) {
      if (res[k]) out.add(batch[k]);
    }
  }
  return out;
}

/// Живое видео RTSP. При обрыве переподключается само.
class RtspView extends StatefulWidget {
  final LCam cam;
  const RtspView({super.key, required this.cam});

  @override
  State<RtspView> createState() => _RtspViewState();
}

class _RtspViewState extends State<RtspView> {
  late final Player _p;
  late final VideoController _vc;
  String? _err;
  Timer? _retry;
  bool _playing = false;

  @override
  void initState() {
    super.initState();
    _p = Player();
    _vc = VideoController(_p);
    _p.stream.error.listen((e) {
      if (!mounted) return;
      final clean = e.replaceAll(widget.cam.url, 'камера').replaceAll(widget.cam.pass.isEmpty ? '\u0000' : widget.cam.pass, '***');
      setState(() {
        _err = clean;
        _playing = false;
      });
      _later();
    });
    _p.stream.playing.listen((v) {
      if (mounted && v) setState(() => _err = null);
      _playing = v;
    });
    _open();
  }

  Future<void> _open() async {
    try {
      try {
        final pl = _p.platform as dynamic;
        await pl.setProperty('demuxer-lavf-o', 'rtsp_transport=tcp');
        await pl.setProperty('cache', 'no');
      } catch (_) {
        // настройки необязательны
      }
      await _p.open(Media(widget.cam.url));
    } catch (e) {
      if (mounted) setState(() => _err = 'Не удалось открыть видео');
      _later();
    }
  }

  void _later() {
    _retry?.cancel();
    _retry = Timer(const Duration(seconds: 5), () {
      if (mounted && !_playing) _open();
    });
  }

  @override
  void dispose() {
    _retry?.cancel();
    _p.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Stack(fit: StackFit.expand, children: [
      Container(color: Colors.black),
      Video(controller: _vc, controls: NoVideoControls, fit: BoxFit.contain),
      if (_err != null)
        Positioned(
          left: 8,
          right: 8,
          bottom: 8,
          child: Text('Нет видео: $_err', maxLines: 3, textAlign: TextAlign.center, style: const TextStyle(color: Color(0xFFF0883E), fontSize: 12)),
        ),
    ]);
  }
}

class LiveLocal extends StatelessWidget {
  final LCam cam;
  const LiveLocal({super.key, required this.cam});

  @override
  Widget build(BuildContext context) {
    return Scaffold(appBar: AppBar(title: Text(cam.name)), body: SafeArea(child: RtspView(key: ValueKey(cam.id), cam: cam)));
  }
}

// ===================== Добавление камеры =====================

class CamEditScreen extends StatefulWidget {
  final LCam? cam;
  const CamEditScreen({super.key, this.cam});

  @override
  State<CamEditScreen> createState() => _CamEditScreenState();
}

class _CamEditScreenState extends State<CamEditScreen> {
  final _name = TextEditingController();
  final _ip = TextEditingController();
  final _port = TextEditingController(text: '554');
  final _user = TextEditingController(text: 'admin');
  final _pass = TextEditingController();
  final _path = TextEditingController(text: '/');
  int _brand = 0;
  bool _scanning = false;

  @override
  void initState() {
    super.initState();
    final c = widget.cam;
    if (c != null) {
      _name.text = c.name;
      _ip.text = c.ip;
      _port.text = '${c.port}';
      _user.text = c.user;
      _pass.text = c.pass;
      _path.text = c.path;
    }
  }

  LCam _build() => LCam(
        widget.cam?.id ?? DateTime.now().microsecondsSinceEpoch.toString(),
        _name.text.trim().isEmpty ? 'Камера' : _name.text.trim(),
        _ip.text.trim(),
        int.tryParse(_port.text.trim()) ?? 554,
        _user.text.trim(),
        _pass.text,
        _path.text.trim().isEmpty ? '/' : _path.text.trim(),
      );

  Future<void> _scan() async {
    setState(() => _scanning = true);
    List<String> found = <String>[];
    try {
      found = await scanCameras(port: int.tryParse(_port.text.trim()) ?? 554);
    } catch (_) {}
    if (!mounted) return;
    setState(() => _scanning = false);
    if (found.isEmpty) {
      toast(context, 'Камеры не найдены. Проверьте, что телефон в той же Wi-Fi сети.');
      return;
    }
    final ip = await showDialog<String>(
      context: context,
      builder: (ctx) => SimpleDialog(
        title: const Text('Найденные устройства'),
        children: [for (final h in found) SimpleDialogOption(onPressed: () => Navigator.pop(ctx, h), child: Text(h))],
      ),
    );
    if (ip != null) setState(() => _ip.text = ip);
  }

  void _brandChanged(int? i) {
    if (i == null) return;
    setState(() {
      _brand = i;
      _port.text = '${kBrands[i].port}';
      _path.text = kBrands[i].path;
    });
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: Text(widget.cam == null ? 'Новая камера' : 'Камера')),
      body: SafeArea(
        child: ListView(padding: const EdgeInsets.all(16), children: [
          TextField(controller: _name, decoration: const InputDecoration(labelText: 'Название (например, Касса)', border: OutlineInputBorder())),
          const SizedBox(height: 12),
          InputDecorator(
            decoration: const InputDecoration(labelText: 'Марка камеры', border: OutlineInputBorder()),
            child: DropdownButtonHideUnderline(
              child: DropdownButton<int>(
                isExpanded: true,
                value: _brand,
                items: [for (var i = 0; i < kBrands.length; i++) DropdownMenuItem<int>(value: i, child: Text(kBrands[i].name))],
                onChanged: _brandChanged,
              ),
            ),
          ),
          const SizedBox(height: 12),
          Row(children: [
            Expanded(
              flex: 3,
              child: TextField(controller: _ip, keyboardType: TextInputType.number, decoration: const InputDecoration(labelText: 'IP-адрес камеры', hintText: '192.168.0.64', border: OutlineInputBorder())),
            ),
            const SizedBox(width: 8),
            Expanded(child: TextField(controller: _port, keyboardType: TextInputType.number, decoration: const InputDecoration(labelText: 'Порт', border: OutlineInputBorder()))),
          ]),
          const SizedBox(height: 8),
          OutlinedButton.icon(
            onPressed: _scanning ? null : _scan,
            icon: _scanning ? const SizedBox(width: 16, height: 16, child: CircularProgressIndicator(strokeWidth: 2)) : const Icon(Icons.search),
            label: Text(_scanning ? 'Ищу в Wi-Fi сети…' : 'Найти камеры в сети'),
          ),
          const SizedBox(height: 12),
          TextField(controller: _user, decoration: const InputDecoration(labelText: 'Логин камеры', border: OutlineInputBorder())),
          const SizedBox(height: 12),
          TextField(controller: _pass, obscureText: true, decoration: const InputDecoration(labelText: 'Пароль камеры', border: OutlineInputBorder())),
          const SizedBox(height: 12),
          TextField(controller: _path, decoration: const InputDecoration(labelText: 'Путь потока', border: OutlineInputBorder(), helperText: 'Подставляется по марке. Если видео нет, посмотрите путь в инструкции к камере.')),
          const SizedBox(height: 16),
          Row(children: [
            Expanded(
              child: OutlinedButton(
                onPressed: () {
                  if (_ip.text.trim().isEmpty) {
                    toast(context, 'Введите IP-адрес камеры');
                    return;
                  }
                  Navigator.of(context).push(MaterialPageRoute(builder: (_) => LiveLocal(cam: _build())));
                },
                child: const Text('Проверить'),
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: FilledButton(
                onPressed: () {
                  if (_ip.text.trim().isEmpty) {
                    toast(context, 'Введите IP-адрес камеры');
                    return;
                  }
                  Navigator.of(context).pop(_build());
                },
                child: const Text('Сохранить'),
              ),
            ),
          ]),
        ]),
      ),
    );
  }
}

// ===================== Главный экран без компьютера =====================

class LocalHome extends StatefulWidget {
  const LocalHome({super.key});

  @override
  State<LocalHome> createState() => _LocalHomeState();
}

class _LocalHomeState extends State<LocalHome> {
  List<LCam> _cams = <LCam>[];
  bool _loading = true;
  int _tab = 0;
  int _interval = 8;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final l = await LStore.load();
    if (mounted) {
      setState(() {
        _cams = l;
        _loading = false;
      });
    }
  }

  Future<void> _edit(LCam? c) async {
    final r = await Navigator.of(context).push<LCam>(MaterialPageRoute(builder: (_) => CamEditScreen(cam: c)));
    if (r == null) return;
    final i = _cams.indexWhere((x) => x.id == r.id);
    setState(() {
      if (i >= 0) {
        _cams[i] = r;
      } else {
        _cams.add(r);
      }
    });
    await LStore.save(_cams);
  }

  Future<void> _delete(LCam c) async {
    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Удалить камеру?'),
        content: Text('${c.name}. Это нельзя отменить.'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx, false), child: const Text('Нет')),
          FilledButton(onPressed: () => Navigator.pop(ctx, true), child: const Text('Удалить')),
        ],
      ),
    );
    if (ok == true) {
      setState(() => _cams.removeWhere((x) => x.id == c.id));
      await LStore.save(_cams);
    }
  }

  Widget _camsTab() {
    return Column(children: [
      Expanded(
        child: _cams.isEmpty
            ? const Center(
                child: Padding(
                  padding: EdgeInsets.all(24),
                  child: Text('Камер пока нет. Нажмите «Добавить камеру». Телефон должен быть в одной Wi-Fi сети с камерой.', textAlign: TextAlign.center),
                ),
              )
            : ListView.builder(
                itemCount: _cams.length,
                itemBuilder: (ctx, i) {
                  final c = _cams[i];
                  return Card(
                    margin: const EdgeInsets.symmetric(horizontal: 12, vertical: 5),
                    child: ListTile(
                      leading: const Icon(Icons.videocam, color: kTeal),
                      title: Text(c.name),
                      subtitle: Text('${c.ip}:${c.port}'),
                      onTap: () => Navigator.of(context).push(MaterialPageRoute(builder: (_) => LiveLocal(cam: c))),
                      trailing: PopupMenuButton<String>(
                        onSelected: (v) => v == 'e' ? _edit(c) : _delete(c),
                        itemBuilder: (_) => const [
                          PopupMenuItem(value: 'e', child: Text('Изменить')),
                          PopupMenuItem(value: 'd', child: Text('Удалить')),
                        ],
                      ),
                    ),
                  );
                },
              ),
      ),
      Padding(
        padding: const EdgeInsets.all(12),
        child: Row(children: [
          Expanded(child: FilledButton.icon(onPressed: () => _edit(null), icon: const Icon(Icons.add), label: const Text('Добавить камеру'))),
          const SizedBox(width: 8),
          Expanded(
            child: OutlinedButton.icon(
              onPressed: _cams.isEmpty ? null : () => Navigator.of(context).push(MaterialPageRoute(builder: (_) => GridLocal(cams: _cams))),
              icon: const Icon(Icons.grid_view),
              label: const Text('Сетка 2×2'),
            ),
          ),
        ]),
      ),
    ]);
  }

  Widget _slidesTab() {
    return ListView(padding: const EdgeInsets.all(16), children: [
      const Text('Слайд-шоу: камеры сменяются сами по кругу.'),
      const SizedBox(height: 16),
      Text('Смена каждые $_interval сек'),
      Slider(value: _interval.toDouble(), min: 3, max: 30, divisions: 27, label: '$_interval', onChanged: (v) => setState(() => _interval = v.round())),
      const SizedBox(height: 8),
      FilledButton.icon(
        onPressed: _cams.isEmpty ? null : () => Navigator.of(context).push(MaterialPageRoute(builder: (_) => SlidesLocal(cams: _cams, interval: _interval))),
        icon: const Icon(Icons.slideshow),
        label: const Padding(padding: EdgeInsets.symmetric(vertical: 10), child: Text('Запустить')),
      ),
    ]);
  }

  Widget _aboutTab() {
    return ListView(padding: const EdgeInsets.all(16), children: [
      const Icon(Icons.videocam_rounded, size: 56, color: kTeal),
      const SizedBox(height: 8),
      const Text('Smart Shop CCTV', textAlign: TextAlign.center, style: TextStyle(fontSize: 22, fontWeight: FontWeight.bold)),
      const Text('Версия $kVersion, режим без компьютера', textAlign: TextAlign.center),
      const SizedBox(height: 4),
      const Text('Автор: $kAuthor', textAlign: TextAlign.center, style: TextStyle(color: kTeal)),
      const SizedBox(height: 16),
      const Text('Телефон подключается к камерам напрямую. Записи и журнал в этом режиме не ведутся: для них нужна программа на компьютере. Пароли камер хранятся в защищённом хранилище телефона.', style: TextStyle(color: Colors.white70)),
      const SizedBox(height: 16),
      OutlinedButton.icon(onPressed: () => Navigator.of(context).pop(), icon: const Icon(Icons.arrow_back), label: const Text('К входу на сервер')),
    ]);
  }

  @override
  Widget build(BuildContext context) {
    final pages = <Widget>[_camsTab(), _slidesTab(), _aboutTab()];
    return Scaffold(
      appBar: AppBar(title: const Text('Камеры напрямую')),
      body: _loading ? const Center(child: CircularProgressIndicator()) : pages[_tab],
      bottomNavigationBar: NavigationBar(
        selectedIndex: _tab,
        onDestinationSelected: (i) => setState(() => _tab = i),
        destinations: const [
          NavigationDestination(icon: Icon(Icons.videocam_outlined), selectedIcon: Icon(Icons.videocam), label: 'Камеры'),
          NavigationDestination(icon: Icon(Icons.slideshow_outlined), selectedIcon: Icon(Icons.slideshow), label: 'Слайд-шоу'),
          NavigationDestination(icon: Icon(Icons.info_outline), selectedIcon: Icon(Icons.info), label: 'О программе'),
        ],
      ),
    );
  }
}

/// Сетка 2×2: по 4 камеры на странице.
class GridLocal extends StatefulWidget {
  final List<LCam> cams;
  const GridLocal({super.key, required this.cams});

  @override
  State<GridLocal> createState() => _GridLocalState();
}

class _GridLocalState extends State<GridLocal> {
  int _page = 0;

  @override
  Widget build(BuildContext context) {
    final pages = (widget.cams.length / 4).ceil();
    final from = _page * 4;
    final list = widget.cams.sublist(from, min(from + 4, widget.cams.length));
    return Scaffold(
      appBar: AppBar(title: Text('Камеры, страница ${_page + 1} из $pages')),
      body: SafeArea(
        child: Column(children: [
          Expanded(
            child: GridView.count(
              crossAxisCount: 2,
              childAspectRatio: 16 / 11,
              mainAxisSpacing: 4,
              crossAxisSpacing: 4,
              padding: const EdgeInsets.all(4),
              children: [
                for (final c in list)
                  Stack(fit: StackFit.expand, children: [
                    RtspView(key: ValueKey('${c.id}-$_page'), cam: c),
                    Positioned(left: 0, right: 0, top: 0, child: Container(color: Colors.black54, padding: const EdgeInsets.all(3), child: Text(c.name, maxLines: 1, overflow: TextOverflow.ellipsis, style: const TextStyle(fontSize: 12)))),
                  ]),
              ],
            ),
          ),
          if (pages > 1)
            Row(mainAxisAlignment: MainAxisAlignment.center, children: [
              IconButton(onPressed: _page > 0 ? () => setState(() => _page--) : null, icon: const Icon(Icons.chevron_left)),
              Text('${_page + 1} / $pages'),
              IconButton(onPressed: _page < pages - 1 ? () => setState(() => _page++) : null, icon: const Icon(Icons.chevron_right)),
            ]),
        ]),
      ),
    );
  }
}

class SlidesLocal extends StatefulWidget {
  final List<LCam> cams;
  final int interval;
  const SlidesLocal({super.key, required this.cams, required this.interval});

  @override
  State<SlidesLocal> createState() => _SlidesLocalState();
}

class _SlidesLocalState extends State<SlidesLocal> {
  int _i = 0;
  bool _paused = false;
  Timer? _t;

  @override
  void initState() {
    super.initState();
    _t = Timer.periodic(Duration(seconds: widget.interval), (_) {
      if (!_paused && mounted) _go(1);
    });
  }

  void _go(int d) {
    final n = widget.cams.length;
    setState(() => _i = (_i + d + n) % n);
  }

  @override
  void dispose() {
    _t?.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final c = widget.cams[_i];
    return Scaffold(
      appBar: AppBar(title: Text(c.name)),
      body: SafeArea(
        child: Column(children: [
          Expanded(child: RtspView(key: ValueKey('${c.id}-$_i'), cam: c)),
          Row(mainAxisAlignment: MainAxisAlignment.center, children: [
            IconButton(iconSize: 36, onPressed: () => _go(-1), icon: const Icon(Icons.skip_previous)),
            IconButton(iconSize: 44, onPressed: () => setState(() => _paused = !_paused), icon: Icon(_paused ? Icons.play_arrow : Icons.pause)),
            IconButton(iconSize: 36, onPressed: () => _go(1), icon: const Icon(Icons.skip_next)),
            const SizedBox(width: 12),
            Text('${_i + 1} / ${widget.cams.length}'),
          ]),
        ]),
      ),
    );
  }
}
