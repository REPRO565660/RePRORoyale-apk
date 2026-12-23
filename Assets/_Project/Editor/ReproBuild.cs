using System.Collections.Generic;
using System.IO;
using TMPro;
using UnityEditor;
using UnityEditor.Build.Reporting;
using UnityEditor.Events;
using UnityEditor.PackageManager;
using UnityEditor.SceneManagement;
using UnityEngine;
using UnityEngine.EventSystems;
using UnityEngine.Events;
using UnityEngine.SceneManagement;
using UnityEngine.UI;

/// Сборка RePRO Royale без ручных шагов в редакторе Unity.
/// Создаёт три сцены (MainMenu, LanLobby, Island_Map01) со всеми ссылками и кнопками,
/// настраивает Player Settings и собирает APK в build/Android/RePRORoyale.apk.
/// Вызывается из GitHub Actions (buildMethod = ReproBuild.BuildApk) и из меню RePRO.
public static class ReproBuild
{
    private const string AppId = "com.repro.royale";
    private const string ScenesFolder = "Assets/Scenes";
    private const string MenuScene = ScenesFolder + "/MainMenu.unity";
    private const string LobbyScene = ScenesFolder + "/LanLobby.unity";
    private const string MatchScene = ScenesFolder + "/Island_Map01.unity";
    private const string ApkRelativePath = "build/Android/RePRORoyale.apk";

    private static readonly Color PanelColor = new Color(0.07f, 0.08f, 0.10f, 0.96f);
    private static readonly Color ButtonColor = new Color(0.20f, 0.32f, 0.42f, 1f);
    private static readonly Color AccentColor = new Color(0.90f, 0.45f, 0.15f, 1f);

    /// Точка входа для CI: buildMethod = ReproBuild.BuildApk
    public static void BuildApk()
    {
        try
        {
            EnsureTmpEssentials();
            ConfigurePlayer();
            ConfigureGraphics();
            ConfigureInput();
            ConfigureIcons();
            CreateScenes();
            if (PreviewShots.Requested) PreviewShots.Run();

            string apkPath = Path.Combine(ProjectRoot(), ApkRelativePath);
            Directory.CreateDirectory(Path.GetDirectoryName(apkPath));

            BuildReport report = BuildPipeline.BuildPlayer(new BuildPlayerOptions
            {
                scenes = new[] { MenuScene, LobbyScene, MatchScene },
                locationPathName = apkPath,
                target = BuildTarget.Android,
                // С ключом — обычная версия: быстрее и без отладочного окна поверх игры.
                // Без ключа — Development: Gradle подписывает её сам, иначе телефон APK не примет.
                options = ConfigureSigning() ? BuildOptions.None : BuildOptions.Development,
            });

            BuildSummary summary = report.summary;
            if (summary.result != BuildResult.Succeeded)
            {
                Fail("Сборка APK не удалась: " + summary.result + ", ошибок: " + summary.totalErrors);
                return;
            }
            Debug.Log("APK собран: " + apkPath + " (" + summary.totalSize + " байт)");
        }
        catch (System.Exception e)
        {
            Fail("Сборка APK прервана исключением: " + e);
        }
    }

    /// Ключ подписи хранится в кэше GitHub Actions, а не в коде. Он один и тот же, поэтому новая версия ставится поверх старой
    private static bool ConfigureSigning()
    {
        string key = Path.GetFullPath(Path.Combine(ProjectRoot(), ".signing/debug.keystore"));
        bool found = File.Exists(key);
        PlayerSettings.Android.useCustomKeystore = found;
        if (found)
        {
            PlayerSettings.Android.keystoreName = key;
            PlayerSettings.Android.keystorePass = "android";
            PlayerSettings.Android.keyaliasName = "androiddebugkey";
            PlayerSettings.Android.keyaliasPass = "android";
        }
        Debug.Log("Ключ подписи: " + (found ? "есть" : "нет, собираю отладочную версию"));
        return found;
    }

    /// Проверочная сборка для Linux: её запускает GitHub Actions в рабочих ветках (Scripts/Core/Probe.cs)
    public static void BuildProbe()
    {
        try
        {
            EnsureTmpEssentials();
            ConfigureGraphics();
            ConfigureInput();
            CreateScenes();
            string path = Path.Combine(ProjectRoot(), "build/Probe/RePRO.x86_64");
            Directory.CreateDirectory(Path.GetDirectoryName(path));
            EditorUserBuildSettings.SwitchActiveBuildTarget(BuildTargetGroup.Standalone, BuildTarget.StandaloneLinux64);
            PlayerSettings.SetScriptingBackend(BuildTargetGroup.Standalone, ScriptingImplementation.Mono2x);
            PlayerSettings.fullScreenMode = FullScreenMode.Windowed;
            PlayerSettings.runInBackground = true;      // на сборочной машине окно никогда не получает фокус
            PlayerSettings.defaultScreenWidth = 1120;
            PlayerSettings.defaultScreenHeight = 504;
            PlayerSettings.SetUseDefaultGraphicsAPIs(BuildTarget.StandaloneLinux64, false);
            PlayerSettings.SetGraphicsAPIs(BuildTarget.StandaloneLinux64, new[] { UnityEngine.Rendering.GraphicsDeviceType.OpenGLCore });
            BuildReport report = BuildPipeline.BuildPlayer(new BuildPlayerOptions
            {
                scenes = new[] { MenuScene, LobbyScene, MatchScene },
                locationPathName = path,
                target = BuildTarget.StandaloneLinux64,
                options = BuildOptions.Development,
            });
            if (report.summary.result != BuildResult.Succeeded) Fail("Проверочная сборка не удалась");
            else Debug.Log("Проверочная сборка готова");
        }
        catch (System.Exception e)
        {
            Fail("Проверочная сборка прервана исключением: " + e);
        }
    }

    [MenuItem("RePRO/Собрать APK")]
    public static void BuildApkFromMenu()
    {
        BuildApk();
    }

    [MenuItem("RePRO/Пересоздать сцены")]
    public static void RecreateScenesFromMenu()
    {
        bool confirmed = EditorUtility.DisplayDialog(
            "RePRO",
            "Пересоздать сцены MainMenu, LanLobby и Island_Map01? Одноимённые сцены будут перезаписаны.",
            "Пересоздать", "Отмена");
        if (!confirmed) return;

        EnsureTmpEssentials();
        CreateScenes();
    }

    private static string ProjectRoot()
    {
        return Path.GetDirectoryName(Application.dataPath);
    }

    private static void Fail(string message)
    {
        Debug.LogError(message);
        // В батч-режиме (CI) завершаем Unity с кодом ошибки; в редакторе проект не закрываем.
        if (Application.isBatchMode) EditorApplication.Exit(1);
    }

    private static void ConfigurePlayer()
    {
        PlayerSettings.companyName = "RePRO Labs";
        PlayerSettings.productName = "RePRO Royale";
        PlayerSettings.bundleVersion = "0.1";
        PlayerSettings.SetApplicationIdentifier(BuildTargetGroup.Android, AppId);
        PlayerSettings.Android.bundleVersionCode = 1;
        PlayerSettings.Android.minSdkVersion = AndroidSdkVersions.AndroidApiLevel24;
        PlayerSettings.Android.targetSdkVersion = AndroidSdkVersions.AndroidApiLevelAuto;
        PlayerSettings.Android.targetArchitectures = AndroidArchitecture.ARMv7 | AndroidArchitecture.ARM64;
        // IL2CPP: Mono не умеет ARM64, а новые телефоны 32-битные игры уже не запускают. Заодно код работает быстрее.
        PlayerSettings.SetScriptingBackend(BuildTargetGroup.Android, ScriptingImplementation.IL2CPP);
        PlayerSettings.SetManagedStrippingLevel(BuildTargetGroup.Android, ManagedStrippingLevel.Minimal);
        EditorUserBuildSettings.buildAppBundle = false;
        EditorUserBuildSettings.SwitchActiveBuildTarget(BuildTargetGroup.Android, BuildTarget.Android);
    }

    /// Оси геймпада «Pad1…Pad16» и крестовина для меню. Обычный Unity-проект знает только две оси левого стика
    private static void ConfigureInput()
    {
        Object[] found = AssetDatabase.LoadAllAssetsAtPath("ProjectSettings/InputManager.asset");
        Object manager = found.Length > 0 ? found[0] : Unsupported.GetSerializedAssetInterfaceSingleton("InputManager");
        if (manager == null) throw new System.InvalidOperationException("Не найдены настройки ввода Unity");
        var so = new SerializedObject(manager);
        SerializedProperty axes = so.FindProperty("m_Axes");
        for (int i = 0; i < axes.arraySize; i++)
            if (axes.GetArrayElementAtIndex(i).FindPropertyRelative("m_Name").stringValue == "Pad1") return;

        for (int i = 1; i <= PadInput.Axes; i++) AddAxis(axes, "Pad" + i, i - 1, 0f, false);
        AddAxis(axes, "Horizontal", 4, 0.3f, false);     // крестовина: выбор кнопок в меню
        AddAxis(axes, "Vertical", 5, 0.3f, true);
        so.ApplyModifiedPropertiesWithoutUndo();
        AssetDatabase.SaveAssets();
        Debug.Log("Оси ввода: " + axes.arraySize);
    }

    private static void AddAxis(SerializedProperty axes, string name, int axis, float dead, bool invert)
    {
        axes.arraySize++;
        SerializedProperty a = axes.GetArrayElementAtIndex(axes.arraySize - 1);
        a.FindPropertyRelative("m_Name").stringValue = name;
        foreach (string field in new[] { "descriptiveName", "descriptiveNegativeName", "negativeButton", "positiveButton", "altNegativeButton", "altPositiveButton" })
            a.FindPropertyRelative(field).stringValue = "";
        a.FindPropertyRelative("gravity").floatValue = 0f;
        a.FindPropertyRelative("dead").floatValue = dead;
        a.FindPropertyRelative("sensitivity").floatValue = 1f;
        a.FindPropertyRelative("snap").boolValue = false;
        a.FindPropertyRelative("invert").boolValue = invert;
        a.FindPropertyRelative("type").intValue = 2;      // ось джойстика
        a.FindPropertyRelative("axis").intValue = axis;
        a.FindPropertyRelative("joyNum").intValue = 0;    // любой геймпад
    }

    /// Иконка приложения: обычная, круглая и адаптивная (фон и передний слой) для Android 8 и новее
    private static void ConfigureIcons()
    {
        Texture2D square = Icon("icon"), round = Icon("icon_round"), back = Icon("icon_back"), front = Icon("icon_front");
        foreach (PlatformIconKind kind in PlayerSettings.GetSupportedIconKindsForPlatform(BuildTargetGroup.Android))
        {
            PlatformIcon[] icons = PlayerSettings.GetPlatformIcons(BuildTargetGroup.Android, kind);
            foreach (PlatformIcon icon in icons)
            {
                if (icon.maxLayerCount > 1) icon.SetTextures(back, front);
                else icon.SetTexture(kind.ToString().Contains("Round") ? round : square);
            }
            PlayerSettings.SetPlatformIcons(BuildTargetGroup.Android, kind, icons);
            Debug.Log("Иконка " + kind + ": размеров " + icons.Length);
        }
        PlayerSettings.SplashScreen.backgroundColor = new Color(0.02f, 0.025f, 0.05f);
    }

    private static Texture2D Icon(string name)
    {
        var t = AssetDatabase.LoadAssetAtPath<Texture2D>("Assets/_Project/Icon/" + name + ".png");
        if (t == null) throw new FileNotFoundException("Нет иконки " + name);
        return t;
    }

    /// Линейный цвет для реалистичного света; варианты шейдеров для пачек одинаковых моделей не вырезаются
    private static void ConfigureGraphics()
    {
        PlayerSettings.colorSpace = ColorSpace.Linear;
        PlayerSettings.gpuSkinning = true;
        PlayerSettings.SetUseDefaultGraphicsAPIs(BuildTarget.Android, false);
        PlayerSettings.SetGraphicsAPIs(BuildTarget.Android, new[] { UnityEngine.Rendering.GraphicsDeviceType.OpenGLES3, UnityEngine.Rendering.GraphicsDeviceType.Vulkan });
        PlayerSettings.defaultInterfaceOrientation = UIOrientation.LandscapeLeft;
        var gs = new SerializedObject(UnityEngine.Rendering.GraphicsSettings.GetGraphicsSettings());
        SerializedProperty strip = gs.FindProperty("m_InstancingStripping");
        if (strip != null) strip.intValue = 2;       // Keep All
        gs.ApplyModifiedPropertiesWithoutUndo();
    }

    /// TextMeshPro без своих ресурсов не рисует текст. AssetDatabase.ImportPackage в сборке без окна откладывается
    /// до следующего кадра редактора, и сцены создаются без шрифта, поэтому пакет распаковывается здесь же.
    private static void EnsureTmpEssentials()
    {
        const string settings = "Assets/TextMesh Pro/Resources/TMP Settings.asset";
        if (!File.Exists(Path.Combine(ProjectRoot(), settings)))
        {
            UnityEditor.PackageManager.PackageInfo info = UnityEditor.PackageManager.PackageInfo.FindForAssembly(typeof(TMP_Text).Assembly);
            if (info == null) throw new FileNotFoundException("Не найден пакет TextMeshPro");
            string[] found = Directory.GetFiles(info.resolvedPath, "TMP Essential Resources.unitypackage", SearchOption.AllDirectories);
            if (found.Length == 0) throw new FileNotFoundException("В пакете TextMeshPro нет TMP Essential Resources");
            Debug.Log("Ресурсы текста: файлов " + Unpack(found[0]));
            AssetDatabase.Refresh(ImportAssetOptions.ForceSynchronousImport | ImportAssetOptions.ForceUpdate);
        }
        TMP_Settings s = AssetDatabase.LoadAssetAtPath<TMP_Settings>(settings);
        if (s == null || TMP_Settings.defaultFontAsset == null)
            throw new System.InvalidOperationException("Ресурсы текста не загрузились");
        MakeFont(s);
    }

    /// Свой шрифт с кириллицей, как в главном меню. В стандартном шрифте TextMeshPro русских букв нет,
    /// а запасной вмещает их не все. Стрелок в своём шрифте нет: их даёт стандартный через fallback.
    private static void MakeFont(TMP_Settings settings)
    {
        const string source = "Assets/_Project/Fonts/Oswald.ttf", path = "Assets/TextMesh Pro/Repro.asset";
        TMP_FontAsset font = AssetDatabase.LoadAssetAtPath<TMP_FontAsset>(path);
        if (font == null)
        {
            Font ttf = AssetDatabase.LoadAssetAtPath<Font>(source);
            if (ttf == null) throw new FileNotFoundException("Нет шрифта " + source);
            TMP_FontAsset basic = TMP_Settings.defaultFontAsset;
            font = TMP_FontAsset.CreateFontAsset(ttf, 72, 8, UnityEngine.TextCore.LowLevel.GlyphRenderMode.SDFAA, 1024, 2048);
            if (font == null) throw new System.InvalidOperationException("Шрифт не создан");
            var all = new System.Text.StringBuilder();
            for (char c = ' '; c <= '~'; c++) all.Append(c);
            for (char c = 'А'; c <= 'я'; c++) all.Append(c);
            all.Append("Ёё«»°×©—–…•№−");
            if (!font.TryAddCharacters(all.ToString(), out string missing))
                throw new System.InvalidOperationException("В шрифте нет знаков: " + missing);
            font.name = "Repro";
            font.fallbackFontAssetTable = new List<TMP_FontAsset> { basic };
            AssetDatabase.CreateAsset(font, path);
            font.material.name = "Repro Material";
            AssetDatabase.AddObjectToAsset(font.material, font);
            foreach (Texture2D t in font.atlasTextures)
            {
                t.name = "Repro Atlas";
                AssetDatabase.AddObjectToAsset(t, font);
            }
            EditorUtility.SetDirty(font);
        }
        var so = new SerializedObject(settings);
        so.FindProperty("m_defaultFontAsset").objectReferenceValue = font;
        so.ApplyModifiedPropertiesWithoutUndo();
        EditorUtility.SetDirty(settings);
        AssetDatabase.SaveAssets();
        if (TMP_Settings.defaultFontAsset != font) throw new System.InvalidOperationException("Шрифт не назначен");
        Debug.Log("Шрифт для текста: " + font.name + ", знаков " + font.characterTable.Count + ", листов " + font.atlasTextures.Length);
    }

    /// Распаковывает .unitypackage (tar.gz: папка на каждый файл с asset, asset.meta и pathname) в проект
    private static int Unpack(string package)
    {
        var parts = new Dictionary<string, byte[]>();
        using (var gz = new System.IO.Compression.GZipStream(File.OpenRead(package), System.IO.Compression.CompressionMode.Decompress))
        using (var all = new MemoryStream())
        {
            gz.CopyTo(all);
            byte[] tar = all.ToArray();
            for (int at = 0; at + 512 <= tar.Length && tar[at] != 0;)
            {
                string name = System.Text.Encoding.ASCII.GetString(tar, at, 100).TrimEnd('\0', ' ');
                string octal = System.Text.Encoding.ASCII.GetString(tar, at + 124, 12).Trim('\0', ' ');
                int size = octal.Length > 0 ? System.Convert.ToInt32(octal, 8) : 0;
                var body = new byte[size];
                System.Array.Copy(tar, at + 512, body, 0, size);
                if (size > 0) parts[name.StartsWith("./") ? name.Substring(2) : name] = body;
                at += 512 + (size + 511) / 512 * 512;
            }
        }
        int files = 0;
        string root = Path.GetFullPath(ProjectRoot()) + Path.DirectorySeparatorChar;
        foreach (KeyValuePair<string, byte[]> p in parts)
        {
            if (!p.Key.EndsWith("/pathname")) continue;
            string id = p.Key.Substring(0, p.Key.Length - "/pathname".Length);
            string path = Path.GetFullPath(Path.Combine(root, System.Text.Encoding.UTF8.GetString(p.Value).Split('\n')[0].Trim()));
            if (!path.StartsWith(root + "Assets")) continue;
            Directory.CreateDirectory(Path.GetDirectoryName(path));
            if (parts.TryGetValue(id + "/asset", out byte[] data)) { File.WriteAllBytes(path, data); files++; }
            else Directory.CreateDirectory(path);
            if (parts.TryGetValue(id + "/asset.meta", out byte[] meta)) File.WriteAllBytes(path + ".meta", meta);
        }
        return files;
    }

    private static void CreateScenes()
    {
        Directory.CreateDirectory(ScenesFolder);
        AssetDatabase.Refresh();

        CreateMenuScene();
        CreateLobbyScene();
        CreateMatchScene();

        EditorBuildSettings.scenes = new[]
        {
            new EditorBuildSettingsScene(MenuScene, true),
            new EditorBuildSettingsScene(LobbyScene, true),
            new EditorBuildSettingsScene(MatchScene, true),
        };
        AssetDatabase.Refresh();
    }

    // ---------- Сцена MainMenu ----------

    private static void CreateMenuScene()
    {
        Scene scene = EditorSceneManager.NewScene(NewSceneSetup.DefaultGameObjects, NewSceneMode.Single);
        EnsureEventSystem();

        Canvas canvas = MakeCanvas("Меню");
        Transform root = canvas.transform;
        MainMenu menu = canvas.gameObject.AddComponent<MainMenu>();

        // Рисует только интерфейс: камера нужна лишь для чёрного фона
        Camera.main.clearFlags = CameraClearFlags.SolidColor;
        Camera.main.backgroundColor = Color.black;
        Camera.main.cullingMask = 0;

        MenuScreen screen = canvas.gameObject.AddComponent<MenuScreen>();
        RectTransform artRect = MakeRect(root, "Картинка", new Vector2(0.5f, 0.5f), Vector2.zero, new Vector2(2100f, 1181f));
        RawImage art = artRect.gameObject.AddComponent<RawImage>();
        art.texture = Resources.Load<Texture2D>("Art/Menu/menu_bg");
        art.raycastTarget = false;

        // Колонка слева: логотип, кнопки, чувствительность. MenuScreen выдвигает их по очереди
        RectTransform column = MakeRect(root, "Колонка", new Vector2(0f, 0.5f), new Vector2(370f, 0f), new Vector2(500f, 1000f));
        Picture(column, "logo", 335f, new Vector2(580f, 235f), -20f);
        Button play = MenuButton(column, "play", 150f);
        Button lan = MenuButton(column, "lan", 50f);
        Button pad = MenuButton(column, "controls", -43f);
        Button about = MenuButton(column, "about", -136f);
        Button quit = MenuButton(column, "quit", -229f);
        Picture(column, "sens", -314f, new Vector2(500f, 38f), 0f);
        Slider sensitivity = MakeSlider(column, new Vector2(0f, -362f));
        sensitivity.gameObject.AddComponent<CanvasGroup>();

        RectTransform aboutPanel = MakePanel(root, "О игре: панель", PanelColor);
        TMP_Text aboutText = AddText(MakeRect(aboutPanel, "О игре: текст", new Vector2(0.5f, 0.5f), new Vector2(0f, 60f), new Vector2(1100f, 420f)),
            "", 40f, TextAlignmentOptions.Center);
        Button close = MakeButton(aboutPanel, "Закрыть", new Vector2(0.5f, 0.5f), new Vector2(0f, -260f), new Vector2(400f, 100f), 44f);
        aboutPanel.gameObject.SetActive(false);

        RectTransform blackPanel = MakePanel(root, "Затемнение", Color.black);
        CanvasGroup black = blackPanel.gameObject.AddComponent<CanvasGroup>();
        black.blocksRaycasts = false;

        Wire(screen, "art", art);
        Wire(screen, "column", column);
        Wire(screen, "black", black);
        Wire(menu, "screen", screen);
        Wire(menu, "sensitivity", sensitivity);
        Wire(menu, "aboutPanel", aboutPanel.gameObject);
        Wire(menu, "aboutText", aboutText);

        AddClick(play, menu.Play);
        AddClick(lan, menu.OpenLan);
        AddClick(pad, menu.OpenControls);
        AddClick(about, menu.OpenAbout);
        AddClick(close, menu.CloseAbout);
        AddClick(quit, menu.Quit);

        SaveScene(scene, MenuScene);
    }

    // ---------- Сцена LanLobby ----------

    private static void CreateLobbyScene()
    {
        Scene scene = EditorSceneManager.NewScene(NewSceneSetup.DefaultGameObjects, NewSceneMode.Single);
        // LanLobby сам строит интерфейс и создаёт EventSystem, если его нет.
        new GameObject("Лобби по Wi-Fi").AddComponent<LanLobby>();
        SaveScene(scene, LobbyScene);
    }

    // ---------- Сцена Island_Map01 ----------

    private static void CreateMatchScene()
    {
        Scene scene = EditorSceneManager.NewScene(NewSceneSetup.DefaultGameObjects, NewSceneMode.Single);
        EnsureEventSystem();

        WorldArt.ApplyLighting();       // туман и свет сохраняются в сцене, чтобы Unity не вырезал их из шейдеров
        ThirdPersonCamera cam = Camera.main.gameObject.AddComponent<ThirdPersonCamera>();
        IslandBuilder island = new GameObject("Остров").AddComponent<IslandBuilder>();
        SafeZone zone = new GameObject("Зона").AddComponent<SafeZone>();
        MatchManager match = new GameObject("Матч").AddComponent<MatchManager>();
        Wire(match, "island", island);
        Wire(match, "zone", zone);
        Wire(match, "cam", cam);
        TouchInput touch = new GameObject("Ввод").AddComponent<TouchInput>();

        Canvas canvas = MakeCanvas("HUD");
        Transform root = canvas.transform;
        Hud hud = canvas.gameObject.AddComponent<Hud>();
        InventoryPanel inventory = canvas.gameObject.AddComponent<InventoryPanel>();

        // Надписи и кнопки в одной группе: на время заставки она скрывается целиком
        RectTransform pad = MakeFill(root, "Управление");
        pad.gameObject.AddComponent<CanvasGroup>();

        TMP_Text hp = AddText(MakeRect(pad, "Здоровье", new Vector2(0.5f, 0f), new Vector2(0f, 112f), new Vector2(430f, 44f)),
            "100", 34f, TextAlignmentOptions.Left);
        TMP_Text alive = AddText(MakeRect(pad, "Живые", new Vector2(0.5f, 1f), new Vector2(0f, -40f), new Vector2(1000f, 50f)),
            "", 30f, TextAlignmentOptions.Center);
        TMP_Text zoneText = AddText(MakeRect(pad, "Зона: таймер", new Vector2(1f, 1f), new Vector2(-320f, -40f), new Vector2(560f, 50f)),
            "", 26f, TextAlignmentOptions.Right);
        TMP_Text ammo = AddText(MakeRect(pad, "Патроны", new Vector2(0.5f, 0f), new Vector2(400f, 84f), new Vector2(330f, 110f)),
            "", 32f, TextAlignmentOptions.Left);
        TMP_Text prompt = AddText(MakeRect(pad, "Подсказка", new Vector2(0.5f, 0f), new Vector2(0f, 250f), new Vector2(1000f, 60f)),
            "", 32f, TextAlignmentOptions.Center);

        // Огонь держат пальцем (HoldRelay), остальные кнопки — по нажатию. Второй «Огонь» — под левый палец.
        var br = new Vector2(1f, 0f);
        Button fire = RoundButton(pad, "fire", br, new Vector2(-250f, 330f), 230f);
        fire.GetComponent<Image>().color = new Color(1f, 0.42f, 0.28f, 0.9f);
        fire.gameObject.AddComponent<HoldRelay>();
        Button fireLeft = RoundButton(pad, "fire", new Vector2(0f, 0f), new Vector2(170f, 610f), 140f);
        fireLeft.gameObject.AddComponent<HoldRelay>();
        AddClick(RoundButton(pad, "aim", br, new Vector2(-110f, 560f), 150f), touch.OnAimButton);
        AddClick(RoundButton(pad, "jump", br, new Vector2(-110f, 150f), 140f), touch.OnJumpButton);
        AddClick(RoundButton(pad, "crouch", br, new Vector2(-290f, 120f), 140f), touch.OnCrouchButton);
        AddClick(RoundButton(pad, "reload", br, new Vector2(-460f, 190f), 130f), touch.OnReloadButton);
        AddClick(RoundButton(pad, "swap", br, new Vector2(-480f, 360f), 130f), touch.OnSwitchWeaponButton);
        AddClick(RoundButton(pad, "pickup", br, new Vector2(-330f, 540f), 130f), touch.OnPickupButton);
        AddClick(RoundButton(pad, "bag", new Vector2(0f, 0f), new Vector2(560f, 110f), 120f), inventory.TogglePanel);
        AddClick(RoundButton(pad, "view", new Vector2(1f, 1f), new Vector2(-80f, -140f), 100f), touch.OnViewButton);
        AddClick(RoundButton(pad, "menu", new Vector2(0f, 1f), new Vector2(80f, -80f), 100f), hud.BackToMenu);

        // Рюкзак: сетка 4×3 и справа строка «надето»
        RectTransform invPanel = MakeRect(root, "Рюкзак", new Vector2(0.5f, 0.5f), Vector2.zero, new Vector2(1300f, 720f));
        invPanel.gameObject.AddComponent<Image>().color = PanelColor;
        AddText(MakeRect(invPanel, "Заголовок рюкзака", new Vector2(0.5f, 1f), new Vector2(0f, -50f), new Vector2(1000f, 60f)),
            "Рюкзак", 40f, TextAlignmentOptions.Center);
        RectTransform grid = MakeRect(invPanel, "Сетка слотов", new Vector2(0.5f, 0.5f), new Vector2(-220f, 40f), new Vector2(830f, 290f));
        GridLayoutGroup layout = grid.gameObject.AddComponent<GridLayoutGroup>();
        layout.cellSize = new Vector2(200f, 90f);
        layout.spacing = new Vector2(10f, 10f);
        layout.constraint = GridLayoutGroup.Constraint.FixedColumnCount;
        layout.constraintCount = 4;
        TMP_Text equip = AddText(MakeRect(invPanel, "Экипировка", new Vector2(0.5f, 0.5f), new Vector2(430f, 40f), new Vector2(360f, 290f)),
            "", 26f, TextAlignmentOptions.TopLeft);
        Button invClose = MakeButton(invPanel, "Закрыть", new Vector2(0.5f, 0f), new Vector2(0f, 60f), new Vector2(300f, 90f), 36f);
        AddClick(invClose, inventory.TogglePanel);
        invPanel.gameObject.SetActive(false);

        Wire(inventory, "panel", invPanel.gameObject);
        Wire(inventory, "grid", grid);
        Wire(inventory, "equipText", equip);

        // Итог матча: поверх всего, скрыт до конца матча
        RectTransform result = MakePanel(root, "Итог матча", PanelColor);
        TMP_Text resultText = AddText(MakeRect(result, "Текст итога", new Vector2(0.5f, 0.5f), new Vector2(0f, 150f), new Vector2(1400f, 300f)),
            "", 60f, TextAlignmentOptions.Center);
        Button again = MakeButton(result, "Играть снова", new Vector2(0.5f, 0.5f), new Vector2(-240f, -150f), new Vector2(400f, 110f), 40f);
        Button toMenu = MakeButton(result, "В меню", new Vector2(0.5f, 0.5f), new Vector2(240f, -150f), new Vector2(400f, 110f), 40f);
        AddClick(again, hud.Restart);
        AddClick(toMenu, hud.BackToMenu);
        result.gameObject.SetActive(false);

        Wire(hud, "match", match);
        Wire(hud, "zone", zone);
        Wire(hud, "hpText", hp);
        Wire(hud, "ammoText", ammo);
        Wire(hud, "promptText", prompt);
        Wire(hud, "aliveText", alive);
        Wire(hud, "zoneText", zoneText);
        Wire(hud, "resultPanel", result.gameObject);
        Wire(hud, "resultText", resultText);

        SaveScene(scene, MatchScene);
    }

    // ---------- Вспомогательные функции построения интерфейса ----------

    private static void EnsureEventSystem()
    {
        new GameObject("EventSystem", typeof(EventSystem), typeof(StandaloneInputModule));
    }

    private static Canvas MakeCanvas(string name)
    {
        var go = new GameObject(name, typeof(RectTransform), typeof(Canvas), typeof(CanvasScaler), typeof(GraphicRaycaster));
        var canvas = go.GetComponent<Canvas>();
        canvas.renderMode = RenderMode.ScreenSpaceOverlay;
        var scaler = go.GetComponent<CanvasScaler>();
        scaler.uiScaleMode = CanvasScaler.ScaleMode.ScaleWithScreenSize;
        scaler.referenceResolution = new Vector2(1920f, 1080f);
        scaler.matchWidthOrHeight = 0.5f;
        return canvas;
    }

    private static RectTransform MakeRect(Transform parent, string name, Vector2 anchor, Vector2 pos, Vector2 size)
    {
        var go = new GameObject(name, typeof(RectTransform));
        var rt = (RectTransform)go.transform;
        rt.SetParent(parent, false);
        rt.anchorMin = anchor;
        rt.anchorMax = anchor;
        rt.pivot = new Vector2(0.5f, 0.5f);
        rt.anchoredPosition = pos;
        rt.sizeDelta = size;
        return rt;
    }

    private static RectTransform MakeFill(Transform parent, string name)
    {
        RectTransform rt = MakeRect(parent, name, new Vector2(0.5f, 0.5f), Vector2.zero, Vector2.zero);
        rt.anchorMin = Vector2.zero;
        rt.anchorMax = Vector2.one;
        rt.offsetMin = Vector2.zero;
        rt.offsetMax = Vector2.zero;
        return rt;
    }

    private static RectTransform MakePanel(Transform parent, string name, Color color)
    {
        RectTransform rt = MakeFill(parent, name);
        rt.gameObject.AddComponent<Image>().color = color;
        return rt;
    }

    private static Button MakeButton(Transform parent, string label, Vector2 anchor, Vector2 pos, Vector2 size, float fontSize)
    {
        RectTransform rt = MakeRect(parent, label, anchor, pos, size);
        Image image = rt.gameObject.AddComponent<Image>();
        image.color = ButtonColor;
        Button button = rt.gameObject.AddComponent<Button>();
        button.targetGraphic = image;
        AddText(MakeFill(rt, "Надпись"), label, fontSize, TextAlignmentOptions.Center);
        return button;
    }

    /// Круглая полупрозрачная кнопка с иконкой из Resources/Art/Ui
    private static Button RoundButton(Transform parent, string icon, Vector2 anchor, Vector2 pos, float size)
    {
        RectTransform rt = MakeRect(parent, icon, anchor, pos, new Vector2(size, size));
        Image image = rt.gameObject.AddComponent<Image>();
        image.sprite = Resources.Load<Sprite>("Art/Ui/round");
        image.color = new Color(0.85f, 0.9f, 0.95f, 0.62f);
        Button button = rt.gameObject.AddComponent<Button>();
        button.targetGraphic = image;
        RectTransform ic = MakeRect(rt, "Иконка", new Vector2(0.5f, 0.5f), Vector2.zero, new Vector2(size, size) * 0.56f);
        Image i = ic.gameObject.AddComponent<Image>();
        i.sprite = Resources.Load<Sprite>("Art/Ui/" + icon);
        i.raycastTarget = false;
        return button;
    }

    /// Картинка главного экрана из Resources/Art/Menu. shift — сдвиг содержимого внутри строки колонки
    private static Image Picture(Transform column, string name, float y, Vector2 size, float shift)
    {
        RectTransform row = MakeRect(column, name, new Vector2(0.5f, 0.5f), new Vector2(0f, y), new Vector2(500f, size.y));
        row.gameObject.AddComponent<CanvasGroup>();
        RectTransform rt = MakeRect(row, "Картинка", new Vector2(0f, 0.5f), new Vector2(size.x * 0.5f + shift, 0f), size);
        Image image = rt.gameObject.AddComponent<Image>();
        image.sprite = Resources.Load<Sprite>("Art/Menu/" + name);
        image.raycastTarget = false;
        return image;
    }

    private static Button MenuButton(Transform column, string name, float y)
    {
        Image image = Picture(column, name, y, new Vector2(500f, 90f), 0f);
        image.raycastTarget = true;
        Button button = image.gameObject.AddComponent<Button>();
        button.targetGraphic = image;
        ColorBlock c = button.colors;
        c.pressedColor = new Color(0.62f, 0.72f, 0.85f, 1f);
        c.fadeDuration = 0.06f;
        button.colors = c;
        return button;
    }

    private static Slider MakeSlider(Transform parent, Vector2 pos)
    {
        RectTransform root = MakeRect(parent, "Чувствительность", new Vector2(0.5f, 0.5f), pos, new Vector2(500f, 44f));
        // Широкая невидимая область ловит палец, видна только тонкая линия
        root.gameObject.AddComponent<Image>().color = Color.clear;
        Slider slider = root.gameObject.AddComponent<Slider>();

        RectTransform track = MakeFill(root, "Линия");
        track.offsetMin = new Vector2(4f, 18f);
        track.offsetMax = new Vector2(-4f, -18f);
        track.gameObject.AddComponent<Image>().color = new Color(0.55f, 0.72f, 0.85f, 0.30f);

        RectTransform area = MakeFill(root, "Область");
        area.offsetMin = new Vector2(4f, 18f);
        area.offsetMax = new Vector2(-4f, -18f);

        RectTransform fill = MakeFill(area, "Заполнение");
        fill.anchorMax = new Vector2(0f, 1f);
        fill.gameObject.AddComponent<Image>().color = new Color(1f, 0.22f, 0.66f, 1f);

        RectTransform handleArea = MakeFill(root, "Ползунок");
        handleArea.offsetMin = new Vector2(10f, 0f);
        handleArea.offsetMax = new Vector2(-10f, 0f);
        RectTransform handle = MakeRect(handleArea, "Ручка", new Vector2(0.5f, 0.5f), Vector2.zero, new Vector2(44f, 0f));
        Image handleImage = handle.gameObject.AddComponent<Image>();
        handleImage.sprite = Resources.Load<Sprite>("Art/Menu/knob");

        slider.fillRect = fill;
        slider.handleRect = handle;
        slider.targetGraphic = handleImage;
        return slider;
    }

    private static TMP_Text AddText(RectTransform rt, string text, float fontSize, TextAlignmentOptions align)
    {
        var tmp = rt.gameObject.AddComponent<TextMeshProUGUI>();
        tmp.text = text;
        tmp.fontSize = fontSize;
        tmp.alignment = align;
        tmp.color = Color.white;
        tmp.raycastTarget = false;
        return tmp;
    }

    /// Записывает ссылку в приватное поле [SerializeField] компонента.
    private static void Wire(Object target, string field, Object value)
    {
        var so = new SerializedObject(target);
        SerializedProperty prop = so.FindProperty(field);
        if (prop == null)
            throw new System.ArgumentException("Нет поля " + field + " в " + target.GetType().Name);
        prop.objectReferenceValue = value;
        so.ApplyModifiedPropertiesWithoutUndo();
    }

    /// Кнопка вызывает публичный метод без параметров (OnClick в сцене).
    private static void AddClick(Button button, UnityAction action)
    {
        UnityEventTools.AddVoidPersistentListener(button.onClick, action);
    }

    private static void SaveScene(Scene scene, string path)
    {
        if (!EditorSceneManager.SaveScene(scene, path))
            throw new IOException("Не удалось сохранить сцену " + path);
    }
}
