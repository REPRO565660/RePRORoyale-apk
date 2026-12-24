import 'dart:async';
import 'dart:io';
import 'dart:math';
import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:video_player/video_player.dart';

import 'package:media_kit/media_kit.dart';

import 'api.dart';
import 'local.dart';

const String kAppName = 'Smart Shop CCTV';
const String kVersion = '0.1';
const String kAuthor = 'REPRO5656';
const Color kTeal = Color(0xFF2EC4B6);
const Color kNavy = Color(0xFF0E1A2B);

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  MediaKit.ensureInitialized();
  runApp(const CctvApp());
}

class CctvApp extends StatelessWidget {
  const CctvApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: kAppName,
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        useMaterial3: true,
        brightness: Brightness.dark,
        colorScheme: ColorScheme.fromSeed(seedColor: kTeal, brightness: Brightness.dark),
        scaffoldBackgroundColor: kNavy,
        appBarTheme: const AppBarTheme(backgroundColor: Color(0xFF101F33)),
        navigationBarTheme: const NavigationBarThemeData(backgroundColor: Color(0xFF101F33)),
      ),
      home: const StartScreen(),
    );
  }
}

String two(int n) => n.toString().padLeft(2, '0');
String dayText(DateTime d) => '${d.year}-${two(d.month)}-${two(d.day)}';

void toast(BuildContext c, String text) {
  ScaffoldMessenger.of(c).showSnackBar(SnackBar(content: Text(text)));
}

// ===================== Выбор режима =====================

class StartScreen extends StatefulWidget {
  const StartScreen({super.key});

  @override
  State<StartScreen> createState() => _StartScreenState();
}

class _StartScreenState extends State<StartScreen> {
  String? _last;

  @override
  void initState() {
    super.initState();
    SharedPreferences.getInstance().then((p) {
      if (mounted) setState(() => _last = p.getString('mode'));
    });
  }

  Future<void> _open(String mode) async {
    final p = await SharedPreferences.getInstance();
    await p.setString('mode', mode);
    if (!mounted) return;
    await Navigator.of(context).push(MaterialPageRoute(builder: (_) => mode == 'server' ? const LoginScreen() : const LocalHome()));
    if (mounted) setState(() => _last = mode);
  }

  void _about() {
    showDialog<void>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Smart Shop CCTV test'),
        content: const Text('Версия $kVersion\nАвтор: $kAuthor\n\nПросмотр камер магазина: через программу на компьютере или напрямую с телефона.'),
        actions: [TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('Закрыть'))],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: SafeArea(
        child: Center(
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(24),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 440),
              child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
                const Icon(Icons.videocam_rounded, size: 64, color: kTeal),
                const SizedBox(height: 8),
                const Text('SMART SHOP CCTV', textAlign: TextAlign.center, style: TextStyle(fontSize: 24, fontWeight: FontWeight.bold, color: kTeal)),
                const SizedBox(height: 4),
                const Text('Выберите, как подключиться', textAlign: TextAlign.center),
                const SizedBox(height: 24),
                if (_last != null)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 12),
                    child: FilledButton.tonalIcon(
                      onPressed: () => _open(_last!),
                      icon: const Icon(Icons.replay),
                      label: Padding(
                        padding: const EdgeInsets.symmetric(vertical: 12),
                        child: Text(_last == 'server' ? 'Продолжить: вход через сервер' : 'Продолжить: автономный режим'),
                      ),
                    ),
                  ),
                _Choice(
                  icon: Icons.computer,
                  title: 'Вход через сервер',
                  text: 'Программа на компьютере магазина: запись, архив, журнал, роли. Адрес можно не вводить.',
                  onTap: () => _open('server'),
                ),
                const SizedBox(height: 12),
                _Choice(
                  icon: Icons.phone_android,
                  title: 'Автономный режим',
                  text: 'Без компьютера и без сервера: телефон подключается к камерам напрямую.',
                  onTap: () => _open('local'),
                ),
                const SizedBox(height: 12),
                TextButton.icon(onPressed: _about, icon: const Icon(Icons.info_outline), label: const Text('О программе')),
              ]),
            ),
          ),
        ),
      ),
    );
  }
}

class _Choice extends StatelessWidget {
  final IconData icon;
  final String title;
  final String text;
  final VoidCallback onTap;
  const _Choice({required this.icon, required this.title, required this.text, required this.onTap});

  @override
  Widget build(BuildContext context) {
    return Card(
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: Row(children: [
            Icon(icon, size: 40, color: kTeal),
            const SizedBox(width: 16),
            Expanded(
              child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                Text(title, style: const TextStyle(fontSize: 18, fontWeight: FontWeight.bold)),
                const SizedBox(height: 4),
                Text(text, style: const TextStyle(color: Colors.white70)),
              ]),
            ),
            const Icon(Icons.chevron_right),
          ]),
        ),
      ),
    );
  }
}

// ===================== Вход =====================

class LoginScreen extends StatefulWidget {
  const LoginScreen({super.key});

  @override
  State<LoginScreen> createState() => _LoginScreenState();
}

class _LoginScreenState extends State<LoginScreen> {
  final _addr = TextEditingController();
  final _user = TextEditingController();
  final _pass = TextEditingController();
  bool _https = true;
  bool _busy = false;
  String? _error;
  String? _status;
  SharedPreferences? _prefs;

  @override
  void initState() {
    super.initState();
    _loadPrefs();
  }

  Future<void> _loadPrefs() async {
    final p = await SharedPreferences.getInstance();
    if (!mounted) return;
    setState(() {
      _prefs = p;
      _addr.text = p.getString('addr') ?? '';
      _user.text = p.getString('user') ?? '';
      _https = p.getBool('https') ?? true;
    });
  }

  Future<bool> _askTrust(String fp) async {
    final r = await showDialog<bool>(
      context: context,
      barrierDismissible: false,
      builder: (ctx) => AlertDialog(
        title: const Text('Первое подключение'),
        content: Text('Откройте программу на компьютере (Настройки, раздел «Сервер для приложения Android») '
            'и сверьте отпечаток сертификата:\n\n$fp\n\nОн совпадает?'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx, false), child: const Text('Нет')),
          FilledButton(onPressed: () => Navigator.pop(ctx, true), child: const Text('Да, доверять')),
        ],
      ),
    );
    return r == true;
  }

  Future<Found?> _autoFind() async {
    setState(() => _status = 'Ищу сервер в Wi-Fi сети…');
    final list = await Api.discover();
    if (!mounted) return null;
    setState(() => _status = null);
    if (list.isEmpty) return null;
    if (list.length == 1) return list.first;
    return showDialog<Found>(
      context: context,
      builder: (ctx) => SimpleDialog(
        title: const Text('Найдено несколько серверов'),
        children: [
          for (final f in list)
            SimpleDialogOption(onPressed: () => Navigator.pop(ctx, f), child: Text('${f.host}:${f.port}')),
        ],
      ),
    );
  }

  Future<void> _connect() async {
    final p = _prefs;
    if (p == null) return;
    var text = _addr.text.trim();
    text = text.replaceFirst(RegExp(r'^https?://'), '').replaceAll('/', '');
    if (_user.text.trim().isEmpty || _pass.text.isEmpty) {
      setState(() => _error = 'Введите имя и пароль');
      return;
    }
    if (text.isEmpty) {
      setState(() {
        _busy = true;
        _error = null;
      });
      Found? f;
      try {
        f = await _autoFind();
      } catch (_) {
        f = null;
      }
      if (!mounted) return;
      if (f == null) {
        setState(() {
          _busy = false;
          _error = 'Сервер не найден. На компьютере откройте программу, включите сервер (Настройки, «Сервер для приложения Android») и проверьте, что телефон в той же Wi-Fi сети. Или введите адрес вручную.';
        });
        return;
      }
      text = '${f.host}:${f.port}';
      _addr.text = text;
      _https = f.https;
    }
    var host = text;
    var port = _https ? 8443 : 8080;
    final i = text.lastIndexOf(':');
    if (i > 0) {
      host = text.substring(0, i);
      port = int.tryParse(text.substring(i + 1)) ?? port;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      String? pinned;
      if (_https) {
        final fp = await Api.fetchFingerprint(host, port);
        pinned = p.getString('pin:$host:$port');
        if (pinned == null) {
          final ok = await _askTrust(fp);
          if (!ok) {
            if (mounted) setState(() => _busy = false);
            return;
          }
          pinned = fp;
        } else if (pinned != fp) {
          throw ApiError('ВНИМАНИЕ: сертификат сервера изменился. Если вы не меняли сервер, '
              'не входите: возможна подмена. Если меняли, нажмите «Забыть сервер» ниже.');
        }
      }
      final api = Api(host, port, _https, pinned);
      await api.login(_user.text.trim(), _pass.text);
      if (pinned != null) await p.setString('pin:$host:$port', pinned);
      await p.setString('addr', '$host:$port');
      await p.setString('user', _user.text.trim());
      await p.setBool('https', _https);
      if (!mounted) return;
      Navigator.of(context).pushAndRemoveUntil(MaterialPageRoute(builder: (_) => HomeScreen(api: api)), (r) => false);
    } on SocketException {
      final cam = <int>[554, 80, 8000, 37777, 443].contains(port);
      if (mounted) {
        setState(() => _error = cam
            ? 'Это адрес камеры, а нужен адрес компьютера с программой. Сотрите адрес: приложение найдёт сервер само.'
            : 'Не удалось подключиться. Проверьте адрес и что телефон в той же Wi-Fi сети. Можно стереть адрес: приложение найдёт сервер само.');
      }
    } on HandshakeException {
      if (mounted) setState(() => _error = 'Не удалось установить защищённое соединение. Попробуйте выключить HTTPS, если сервер запущен без него.');
    } on TimeoutException {
      if (mounted) setState(() => _error = 'Сервер не отвечает');
    } on ApiError catch (e) {
      if (mounted) setState(() => _error = e.message);
    } catch (e) {
      if (mounted) setState(() => _error = 'Ошибка: $e');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _forget() async {
    final p = _prefs;
    if (p == null) return;
    for (final k in p.getKeys().where((k) => k.startsWith('pin:')).toList()) {
      await p.remove(k);
    }
    if (mounted) toast(context, 'Сохранённые отпечатки удалены');
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Вход через сервер')),
      body: SafeArea(
        child: Center(
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(24),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 420),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  const Icon(Icons.videocam_rounded, size: 64, color: kTeal),
                  const SizedBox(height: 8),
                  const Text('SMART SHOP CCTV', textAlign: TextAlign.center, style: TextStyle(fontSize: 24, fontWeight: FontWeight.bold, color: kTeal)),
                  const SizedBox(height: 4),
                  const Text('Видеонаблюдение для магазина', textAlign: TextAlign.center),
                  const SizedBox(height: 24),
                  TextField(
                    controller: _addr,
                    keyboardType: TextInputType.url,
                    decoration: const InputDecoration(labelText: 'Адрес сервера (можно не вводить)', hintText: 'найдётся сам', border: OutlineInputBorder()),
                  ),
                  const SizedBox(height: 12),
                  TextField(controller: _user, decoration: const InputDecoration(labelText: 'Имя', border: OutlineInputBorder())),
                  const SizedBox(height: 12),
                  TextField(
                    controller: _pass,
                    obscureText: true,
                    onSubmitted: (_) => _connect(),
                    decoration: const InputDecoration(labelText: 'Пароль', border: OutlineInputBorder()),
                  ),
                  SwitchListTile(
                    contentPadding: EdgeInsets.zero,
                    title: const Text('Защищённое соединение (HTTPS)'),
                    value: _https,
                    onChanged: (v) => setState(() => _https = v),
                  ),
                  if (_status != null)
                    Padding(
                      padding: const EdgeInsets.only(bottom: 8),
                      child: Text(_status!, style: const TextStyle(color: kTeal)),
                    ),
                  if (_error != null)
                    Padding(
                      padding: const EdgeInsets.only(bottom: 8),
                      child: Text(_error!, style: const TextStyle(color: Color(0xFFF85149))),
                    ),
                  FilledButton(
                    onPressed: _busy ? null : _connect,
                    child: Padding(
                      padding: const EdgeInsets.symmetric(vertical: 12),
                      child: _busy ? const SizedBox(height: 20, width: 20, child: CircularProgressIndicator(strokeWidth: 2)) : const Text('Подключиться'),
                    ),
                  ),
                  TextButton(onPressed: _forget, child: const Text('Забыть сервер (сбросить отпечатки)')),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

// ===================== Главный экран =====================

class HomeScreen extends StatefulWidget {
  final Api api;
  const HomeScreen({super.key, required this.api});

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> {
  int _tab = 0;
  List<Cam> _cams = <Cam>[];
  List<Map<String, dynamic>> _scn = <Map<String, dynamic>>[];
  bool _loading = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final api = widget.api;
      final cams = await api.cameras();
      var scn = <Map<String, dynamic>>[];
      if (api.can('slides')) {
        scn = await api.scenarios();
      }
      if (!mounted) return;
      setState(() {
        _cams = cams;
        _scn = scn;
        _loading = false;
      });
    } on ApiError catch (e) {
      if (mounted) {
        setState(() {
          _error = e.message;
          _loading = false;
        });
      }
    }
  }

  void _logout() {
    Navigator.of(context).pushAndRemoveUntil(MaterialPageRoute(builder: (_) => const StartScreen()), (r) => false);
  }

  @override
  Widget build(BuildContext context) {
    final api = widget.api;
    final pages = <Widget>[];
    final items = <NavigationDestination>[];
    if (api.can('live')) {
      pages.add(CamerasTab(api: api, cams: _cams));
      items.add(const NavigationDestination(icon: Icon(Icons.videocam_outlined), selectedIcon: Icon(Icons.videocam), label: 'Камеры'));
    }
    if (api.can('slides')) {
      pages.add(SlidesTab(api: api, cams: _cams, scenarios: _scn));
      items.add(const NavigationDestination(icon: Icon(Icons.slideshow_outlined), selectedIcon: Icon(Icons.slideshow), label: 'Слайд-шоу'));
    }
    if (api.can('archive')) {
      pages.add(ArchiveTab(api: api, cams: _cams));
      items.add(const NavigationDestination(icon: Icon(Icons.video_library_outlined), selectedIcon: Icon(Icons.video_library), label: 'Архив'));
    }
    if (api.can('events')) {
      pages.add(EventsTab(api: api));
      items.add(const NavigationDestination(icon: Icon(Icons.list_alt_outlined), selectedIcon: Icon(Icons.list_alt), label: 'События'));
    }
    pages.add(AboutTab(api: api, onLogout: _logout));
    items.add(const NavigationDestination(icon: Icon(Icons.info_outline), selectedIcon: Icon(Icons.info), label: 'О программе'));
    final idx = _tab >= pages.length ? 0 : _tab;

    Widget body;
    if (_loading) {
      body = const Center(child: CircularProgressIndicator());
    } else if (_error != null) {
      body = Center(
        child: Column(mainAxisSize: MainAxisSize.min, children: [
          Text(_error!, textAlign: TextAlign.center),
          const SizedBox(height: 12),
          FilledButton(onPressed: _load, child: const Text('Повторить')),
          TextButton(onPressed: _logout, child: const Text('Выйти')),
        ]),
      );
    } else {
      body = pages[idx];
    }
    return Scaffold(
      appBar: AppBar(
        title: Text(kAppName),
        actions: [IconButton(onPressed: _load, icon: const Icon(Icons.refresh), tooltip: 'Обновить список камер')],
      ),
      body: body,
      bottomNavigationBar: NavigationBar(
        selectedIndex: idx,
        onDestinationSelected: (i) => setState(() => _tab = i),
        destinations: items,
      ),
    );
  }
}

// ===================== Видео =====================

/// Снимок с камеры, обновляется сам.
class SnapshotView extends StatefulWidget {
  final Api api;
  final int camId;
  final int delayMs;
  final int everySec;
  const SnapshotView({super.key, required this.api, required this.camId, this.delayMs = 0, this.everySec = 5});

  @override
  State<SnapshotView> createState() => _SnapshotViewState();
}

class _SnapshotViewState extends State<SnapshotView> {
  Uint8List? _img;
  String? _err;
  Timer? _timer;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    Future.delayed(Duration(milliseconds: widget.delayMs), () {
      if (!mounted) return;
      _load();
      _timer = Timer.periodic(Duration(seconds: widget.everySec), (_) => _load());
    });
  }

  Future<void> _load() async {
    if (_busy || !mounted || !TickerMode.of(context)) return;
    _busy = true;
    try {
      final b = await widget.api.snapshot(widget.camId);
      if (mounted) {
        setState(() {
          _img = b;
          _err = null;
        });
      }
    } catch (e) {
      if (mounted) setState(() => _err = e.toString());
    } finally {
      _busy = false;
    }
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    if (_img != null) {
      return Image.memory(_img!, fit: BoxFit.cover, gaplessPlayback: true, width: double.infinity, height: double.infinity);
    }
    return Container(
      color: Colors.black,
      alignment: Alignment.center,
      padding: const EdgeInsets.all(6),
      child: _err != null
          ? Text(_err!, textAlign: TextAlign.center, style: const TextStyle(fontSize: 11, color: Colors.white54))
          : const SizedBox(height: 22, width: 22, child: CircularProgressIndicator(strokeWidth: 2)),
    );
  }
}

/// Живое видео (MJPEG). При обрыве переподключается сама.
class StreamView extends StatefulWidget {
  final Api api;
  final int camId;
  final int fps;
  const StreamView({super.key, required this.api, required this.camId, this.fps = 6});

  @override
  State<StreamView> createState() => _StreamViewState();
}

class _StreamViewState extends State<StreamView> {
  StreamSubscription<Uint8List>? _sub;
  Uint8List? _frame;
  String? _err;
  Timer? _retry;

  @override
  void initState() {
    super.initState();
    _start();
  }

  void _start() {
    _sub?.cancel();
    _sub = widget.api.mjpeg(widget.camId, fps: widget.fps).listen(
      (f) {
        if (mounted) {
          setState(() {
            _frame = f;
            _err = null;
          });
        }
      },
      onError: (Object e) {
        if (mounted) setState(() => _err = e.toString());
        _later();
      },
      onDone: _later,
      cancelOnError: true,
    );
  }

  void _later() {
    if (!mounted) return;
    _retry?.cancel();
    _retry = Timer(const Duration(seconds: 3), () {
      if (mounted) _start();
    });
  }

  @override
  void dispose() {
    _retry?.cancel();
    _sub?.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Stack(fit: StackFit.expand, children: [
      Container(color: Colors.black),
      if (_frame != null) Image.memory(_frame!, fit: BoxFit.contain, gaplessPlayback: true),
      if (_frame == null && _err == null) const Center(child: CircularProgressIndicator()),
      if (_err != null)
        Positioned(
          left: 8,
          right: 8,
          bottom: 8,
          child: Text(_err!, textAlign: TextAlign.center, style: const TextStyle(color: Color(0xFFF0883E), fontSize: 12)),
        ),
    ]);
  }
}

class LiveScreen extends StatelessWidget {
  final Api api;
  final Cam cam;
  const LiveScreen({super.key, required this.api, required this.cam});

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: Text(cam.name)),
      body: SafeArea(child: StreamView(key: ValueKey(cam.id), api: api, camId: cam.id, fps: 8)),
    );
  }
}

// ===================== Камеры =====================

class CamerasTab extends StatefulWidget {
  final Api api;
  final List<Cam> cams;
  const CamerasTab({super.key, required this.api, required this.cams});

  @override
  State<CamerasTab> createState() => _CamerasTabState();
}

class _CamerasTabState extends State<CamerasTab> {
  String _group = '';

  @override
  Widget build(BuildContext context) {
    final groups = widget.cams.map((c) => c.group).where((g) => g.isNotEmpty).toSet().toList();
    final list = _group.isEmpty ? widget.cams : widget.cams.where((c) => c.group == _group).toList();
    return Column(children: [
      if (groups.isNotEmpty)
        SizedBox(
          height: 52,
          child: ListView(
            scrollDirection: Axis.horizontal,
            padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 8),
            children: [
              Padding(
                padding: const EdgeInsets.only(right: 8),
                child: ChoiceChip(label: const Text('Все'), selected: _group.isEmpty, onSelected: (_) => setState(() => _group = '')),
              ),
              for (final g in groups)
                Padding(
                  padding: const EdgeInsets.only(right: 8),
                  child: ChoiceChip(label: Text(g), selected: _group == g, onSelected: (_) => setState(() => _group = g)),
                ),
            ],
          ),
        ),
      Expanded(
        child: list.isEmpty
            ? const Center(child: Text('Камер нет'))
            : GridView.builder(
                padding: const EdgeInsets.all(8),
                gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
                    crossAxisCount: 2, childAspectRatio: 16 / 11, mainAxisSpacing: 8, crossAxisSpacing: 8),
                itemCount: list.length,
                itemBuilder: (ctx, i) {
                  final c = list[i];
                  return InkWell(
                    onTap: () => Navigator.of(context).push(MaterialPageRoute(builder: (_) => LiveScreen(api: widget.api, cam: c))),
                    child: ClipRRect(
                      borderRadius: BorderRadius.circular(10),
                      child: Stack(fit: StackFit.expand, children: [
                        SnapshotView(key: ValueKey('s${c.id}'), api: widget.api, camId: c.id, delayMs: (i % 6) * 500),
                        Positioned(
                          left: 0,
                          right: 0,
                          bottom: 0,
                          child: Container(
                            color: Colors.black54,
                            padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
                            child: Text(c.name, maxLines: 1, overflow: TextOverflow.ellipsis),
                          ),
                        ),
                      ]),
                    ),
                  );
                },
              ),
      ),
    ]);
  }
}

// ===================== Слайд-шоу =====================

List<List<Cam>> buildSteps(List<Cam> cams, Map<String, dynamic> sc) {
  final kws = ((sc['keywords'] as List?) ?? <dynamic>[]).map((e) => e.toString().toLowerCase()).where((e) => e.isNotEmpty).toList();
  var list = cams;
  if (kws.isNotEmpty) {
    list = cams.where((c) {
      final s = '${c.name} ${c.group}'.toLowerCase();
      return kws.any((k) => s.contains(k));
    }).toList();
  }
  if (list.isEmpty) list = cams;
  final steps = <List<Cam>>[];
  if (sc['mode'] == 'group') {
    final m = <String, List<Cam>>{};
    for (final c in list) {
      m.putIfAbsent(c.group, () => <Cam>[]).add(c);
    }
    for (final g in m.values) {
      for (var i = 0; i < g.length; i += 4) {
        steps.add(g.sublist(i, min(i + 4, g.length)));
      }
    }
  } else {
    for (final c in list) {
      steps.add(<Cam>[c]);
    }
  }
  if (sc['random'] == true) steps.shuffle();
  return steps;
}

class SlidesTab extends StatelessWidget {
  final Api api;
  final List<Cam> cams;
  final List<Map<String, dynamic>> scenarios;
  const SlidesTab({super.key, required this.api, required this.cams, required this.scenarios});

  @override
  Widget build(BuildContext context) {
    if (scenarios.isEmpty) return const Center(child: Text('Сценариев нет'));
    return ListView(padding: const EdgeInsets.all(12), children: [
      const Padding(
        padding: EdgeInsets.only(bottom: 8),
        child: Text('Выберите сценарий. Камеры будут сменяться сами.', style: TextStyle(color: Colors.white70)),
      ),
      for (final s in scenarios)
        Card(
          child: ListTile(
            leading: const Icon(Icons.play_circle_outline, color: kTeal),
            title: Text(s['name'].toString()),
            subtitle: Text('Смена каждые ${(s['interval'] as num?)?.toInt() ?? 8} сек'),
            onTap: () {
              final steps = buildSteps(cams, s);
              if (steps.isEmpty) {
                toast(context, 'Нет камер для показа');
                return;
              }
              Navigator.of(context).push(MaterialPageRoute(builder: (_) => SlideshowScreen(api: api, steps: steps, name: s['name'].toString(), interval: (s['interval'] as num?)?.toInt() ?? 8)));
            },
          ),
        ),
    ]);
  }
}

class SlideshowScreen extends StatefulWidget {
  final Api api;
  final List<List<Cam>> steps;
  final String name;
  final int interval;
  const SlideshowScreen({super.key, required this.api, required this.steps, required this.name, required this.interval});

  @override
  State<SlideshowScreen> createState() => _SlideshowScreenState();
}

class _SlideshowScreenState extends State<SlideshowScreen> {
  int _i = 0;
  bool _paused = false;
  Timer? _timer;

  @override
  void initState() {
    super.initState();
    _restart();
  }

  void _restart() {
    _timer?.cancel();
    _timer = Timer.periodic(Duration(seconds: max(3, widget.interval)), (_) {
      if (!_paused && mounted) _go(1);
    });
  }

  void _go(int d) {
    final n = widget.steps.length;
    setState(() => _i = (_i + d + n) % n);
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final step = widget.steps[_i];
    final title = step.map((c) => c.name).join(', ');
    Widget view;
    if (step.length == 1) {
      view = StreamView(key: ValueKey('v${step.first.id}-$_i'), api: widget.api, camId: step.first.id, fps: 6);
    } else {
      view = GridView.count(
        crossAxisCount: 2,
        childAspectRatio: 16 / 11,
        mainAxisSpacing: 4,
        crossAxisSpacing: 4,
        padding: const EdgeInsets.all(4),
        children: [
          for (final c in step) SnapshotView(key: ValueKey('g${c.id}-$_i'), api: widget.api, camId: c.id, everySec: 3),
        ],
      );
    }
    return Scaffold(
      appBar: AppBar(title: Text('${widget.name}: $title', maxLines: 1, overflow: TextOverflow.ellipsis)),
      body: SafeArea(
        child: Column(children: [
          Expanded(child: view),
          Row(mainAxisAlignment: MainAxisAlignment.center, children: [
            IconButton(iconSize: 36, onPressed: () => _go(-1), icon: const Icon(Icons.skip_previous)),
            IconButton(iconSize: 44, onPressed: () => setState(() => _paused = !_paused), icon: Icon(_paused ? Icons.play_arrow : Icons.pause)),
            IconButton(iconSize: 36, onPressed: () => _go(1), icon: const Icon(Icons.skip_next)),
            const SizedBox(width: 12),
            Text('${_i + 1} / ${widget.steps.length}'),
          ]),
        ]),
      ),
    );
  }
}

// ===================== Архив =====================

class ArchiveTab extends StatefulWidget {
  final Api api;
  final List<Cam> cams;
  const ArchiveTab({super.key, required this.api, required this.cams});

  @override
  State<ArchiveTab> createState() => _ArchiveTabState();
}

class _ArchiveTabState extends State<ArchiveTab> {
  int? _cam;
  DateTime _day = DateTime.now();
  List<Map<String, dynamic>> _items = <Map<String, dynamic>>[];
  bool _busy = false;
  String? _msg;

  Future<void> _pickDay() async {
    final d = await showDatePicker(context: context, initialDate: _day, firstDate: DateTime(2020), lastDate: DateTime.now());
    if (d != null) setState(() => _day = d);
  }

  Future<void> _find() async {
    final cam = _cam ?? (widget.cams.isNotEmpty ? widget.cams.first.id : null);
    if (cam == null) return;
    setState(() {
      _busy = true;
      _msg = null;
    });
    try {
      final r = await widget.api.archive(cam, dayText(_day));
      if (!mounted) return;
      setState(() {
        _cam = cam;
        _items = r;
        _msg = r.isEmpty ? 'За этот день записей нет' : null;
      });
    } on ApiError catch (e) {
      if (mounted) setState(() => _msg = e.message);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _play(Map<String, dynamic> it) async {
    final cam = _cam;
    if (cam == null) return;
    final progress = ValueNotifier<double>(0);
    showDialog<void>(
      context: context,
      barrierDismissible: false,
      builder: (_) => AlertDialog(
        title: const Text('Загрузка записи'),
        content: ValueListenableBuilder<double>(
          valueListenable: progress,
          builder: (_, v, __) => LinearProgressIndicator(value: v == 0 ? null : v),
        ),
      ),
    );
    File? f;
    try {
      final dir = await Directory.systemTemp.createTemp('rec');
      f = File('${dir.path}/${it['file']}');
      await widget.api.download('/api/archive/file/$cam/${it['file']}', f, (p) => progress.value = p);
      if (!mounted) return;
      Navigator.of(context).pop();
      await Navigator.of(context).push(MaterialPageRoute(builder: (_) => PlayerScreen(file: f!, title: '${dayText(_day)} ${it['time']}')));
    } on ApiError catch (e) {
      if (mounted) {
        Navigator.of(context).pop();
        toast(context, e.message);
      }
    } catch (e) {
      if (mounted) {
        Navigator.of(context).pop();
        toast(context, 'Ошибка: $e');
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    if (widget.cams.isEmpty) return const Center(child: Text('Камер нет'));
    return Column(children: [
      Padding(
        padding: const EdgeInsets.all(12),
        child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
          InputDecorator(
            decoration: const InputDecoration(labelText: 'Камера', border: OutlineInputBorder()),
            child: DropdownButtonHideUnderline(
              child: DropdownButton<int>(
                isExpanded: true,
                value: _cam ?? widget.cams.first.id,
                items: [for (final c in widget.cams) DropdownMenuItem<int>(value: c.id, child: Text(c.name))],
                onChanged: (v) => setState(() => _cam = v),
              ),
            ),
          ),
          const SizedBox(height: 8),
          Row(children: [
            Expanded(child: OutlinedButton.icon(onPressed: _pickDay, icon: const Icon(Icons.calendar_today), label: Text(dayText(_day)))),
            const SizedBox(width: 8),
            Expanded(child: FilledButton(onPressed: _busy ? null : _find, child: const Text('Найти'))),
          ]),
        ]),
      ),
      if (_busy) const LinearProgressIndicator(),
      if (_msg != null) Padding(padding: const EdgeInsets.all(12), child: Text(_msg!)),
      Expanded(
        child: ListView.builder(
          itemCount: _items.length,
          itemBuilder: (ctx, i) {
            final it = _items[i];
            final mb = ((it['size'] as num?) ?? 0) / 1048576;
            return ListTile(
              leading: const Icon(Icons.play_circle_outline, color: kTeal),
              title: Text(it['time'].toString()),
              subtitle: Text('${mb.toStringAsFixed(1)} МБ'),
              onTap: () => _play(it),
            );
          },
        ),
      ),
    ]);
  }
}

class PlayerScreen extends StatefulWidget {
  final File file;
  final String title;
  const PlayerScreen({super.key, required this.file, required this.title});

  @override
  State<PlayerScreen> createState() => _PlayerScreenState();
}

class _PlayerScreenState extends State<PlayerScreen> {
  late final VideoPlayerController _c;
  bool _ready = false;
  String? _err;

  @override
  void initState() {
    super.initState();
    _c = VideoPlayerController.file(widget.file);
    _c.initialize().then((_) {
      if (!mounted) return;
      setState(() => _ready = true);
      _c.play();
    }).catchError((Object e) {
      if (mounted) setState(() => _err = 'Не удалось открыть запись');
    });
  }

  @override
  void dispose() {
    _c.dispose();
    widget.file.delete().catchError((Object _) => widget.file);
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: Text(widget.title)),
      body: SafeArea(
        child: _err != null
            ? Center(child: Text(_err!))
            : !_ready
                ? const Center(child: CircularProgressIndicator())
                : Column(children: [
                    Expanded(child: Center(child: AspectRatio(aspectRatio: _c.value.aspectRatio, child: VideoPlayer(_c)))),
                    VideoProgressIndicator(_c, allowScrubbing: true, padding: const EdgeInsets.all(12)),
                    ValueListenableBuilder<VideoPlayerValue>(
                      valueListenable: _c,
                      builder: (_, v, __) => Row(mainAxisAlignment: MainAxisAlignment.center, children: [
                        IconButton(iconSize: 32, onPressed: () => _c.seekTo(v.position - const Duration(seconds: 10)), icon: const Icon(Icons.replay_10)),
                        IconButton(iconSize: 44, onPressed: () => v.isPlaying ? _c.pause() : _c.play(), icon: Icon(v.isPlaying ? Icons.pause : Icons.play_arrow)),
                        IconButton(iconSize: 32, onPressed: () => _c.seekTo(v.position + const Duration(seconds: 10)), icon: const Icon(Icons.forward_10)),
                      ]),
                    ),
                  ]),
      ),
    );
  }
}

// ===================== События =====================

class EventsTab extends StatefulWidget {
  final Api api;
  const EventsTab({super.key, required this.api});

  @override
  State<EventsTab> createState() => _EventsTabState();
}

class _EventsTabState extends State<EventsTab> {
  static const Map<String, String> kinds = {
    '': 'Все',
    'login': 'Вход',
    'cam': 'Камеры',
    'rec': 'Запись',
    'motion': 'Движение',
    'system': 'Система',
  };
  String _kind = '';
  bool _today = true;
  List<Map<String, dynamic>> _rows = <Map<String, dynamic>>[];
  bool _busy = false;
  String? _err;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _busy = true;
      _err = null;
    });
    try {
      final r = await widget.api.events(day: _today ? dayText(DateTime.now()) : '', kind: _kind);
      if (mounted) setState(() => _rows = r);
    } on ApiError catch (e) {
      if (mounted) setState(() => _err = e.message);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Column(children: [
      SizedBox(
        height: 52,
        child: ListView(scrollDirection: Axis.horizontal, padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 8), children: [
          Padding(
            padding: const EdgeInsets.only(right: 8),
            child: FilterChip(
              label: const Text('Только сегодня'),
              selected: _today,
              onSelected: (v) {
                setState(() => _today = v);
                _load();
              },
            ),
          ),
          for (final e in kinds.entries)
            Padding(
              padding: const EdgeInsets.only(right: 8),
              child: ChoiceChip(
                label: Text(e.value),
                selected: _kind == e.key,
                onSelected: (_) {
                  setState(() => _kind = e.key);
                  _load();
                },
              ),
            ),
        ]),
      ),
      if (_busy) const LinearProgressIndicator(),
      if (_err != null) Padding(padding: const EdgeInsets.all(12), child: Text(_err!)),
      Expanded(
        child: RefreshIndicator(
          onRefresh: _load,
          child: _rows.isEmpty && !_busy
              ? ListView(children: const [Padding(padding: EdgeInsets.all(24), child: Center(child: Text('Событий нет')))])
              : ListView.separated(
                  itemCount: _rows.length,
                  separatorBuilder: (_, __) => const Divider(height: 1),
                  itemBuilder: (ctx, i) {
                    final e = _rows[i];
                    final warn = e['level'] == 'warn';
                    final cam = (e['cam'] ?? '').toString();
                    return ListTile(
                      dense: true,
                      leading: Icon(warn ? Icons.warning_amber_rounded : Icons.circle, size: warn ? 24 : 10, color: warn ? const Color(0xFFF0883E) : kTeal),
                      title: Text(e['text'].toString(), style: TextStyle(color: warn ? const Color(0xFFF0883E) : null)),
                      subtitle: Text('${e['time']}${cam.isEmpty ? '' : '  ·  $cam'}'),
                    );
                  },
                ),
        ),
      ),
    ]);
  }
}

// ===================== О программе =====================

class AboutTab extends StatelessWidget {
  final Api api;
  final VoidCallback onLogout;
  const AboutTab({super.key, required this.api, required this.onLogout});

  @override
  Widget build(BuildContext context) {
    return ListView(padding: const EdgeInsets.all(16), children: [
      const Icon(Icons.videocam_rounded, size: 56, color: kTeal),
      const SizedBox(height: 8),
      const Text('Smart Shop CCTV Pro', textAlign: TextAlign.center, style: TextStyle(fontSize: 22, fontWeight: FontWeight.bold)),
      const Text('Версия $kVersion', textAlign: TextAlign.center),
      const SizedBox(height: 4),
      const Text('Автор: $kAuthor', textAlign: TextAlign.center, style: TextStyle(color: kTeal)),
      const SizedBox(height: 20),
      Card(
        child: Padding(
          padding: const EdgeInsets.all(14),
          child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Text('Пользователь: ${api.userName}'),
            Text('Роль: ${api.roleName}'),
            Text('Сервер: ${api.host}:${api.port} (${api.https ? 'HTTPS' : 'без шифрования'})'),
            if (!api.https)
              const Padding(
                padding: EdgeInsets.only(top: 6),
                child: Text('Соединение не зашифровано: пользуйтесь только в своей Wi-Fi сети.', style: TextStyle(color: Color(0xFFF0883E))),
              ),
          ]),
        ),
      ),
      const SizedBox(height: 12),
      const Text('Видео идёт с компьютера магазина. Пароли камер на телефон не передаются.', style: TextStyle(color: Colors.white70)),
      const SizedBox(height: 20),
      OutlinedButton.icon(onPressed: onLogout, icon: const Icon(Icons.logout), label: const Text('Выйти')),
    ]);
  }
}
