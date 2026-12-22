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
    private static readonly Color FireColor = new Color(0.75f, 0.25f, 0.20f, 1f);
    private static readonly Color AccentColor = new Color(0.90f, 0.45f, 0.15f, 1f);

    /// Точка входа для CI: buildMethod = ReproBuild.BuildApk
    public static void BuildApk()
    {
        try
        {
            EnsureTmpEssentials();
            ConfigurePlayer();
            CreateScenes();

            string apkPath = Path.Combine(ProjectRoot(), ApkRelativePath);
            Directory.CreateDirectory(Path.GetDirectoryName(apkPath));

            BuildReport report = BuildPipeline.BuildPlayer(new BuildPlayerOptions
            {
                scenes = new[] { MenuScene, LobbyScene, MatchScene },
                locationPathName = apkPath,
                target = BuildTarget.Android,
                // Development: Gradle собирает debug-вариант и подписывает APK автоматически.
                // Release без своего keystore выходит неподписанным и на телефон не ставится.
                options = BuildOptions.Development,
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
        PlayerSettings.SetScriptingBackend(BuildTargetGroup.Android, ScriptingImplementation.Mono2x);
        EditorUserBuildSettings.buildAppBundle = false;
        EditorUserBuildSettings.SwitchActiveBuildTarget(BuildTargetGroup.Android, BuildTarget.Android);
    }

    /// TextMeshPro без своих ресурсов не рисует текст: импортируем Essential Resources из пакета.
    private static void EnsureTmpEssentials()
    {
        if (AssetDatabase.IsValidFolder("Assets/TextMesh Pro")) return;

        UnityEditor.PackageManager.PackageInfo info = UnityEditor.PackageManager.PackageInfo.FindForPackageName("com.unity.textmeshpro");
        if (info != null && !string.IsNullOrEmpty(info.resolvedPath))
        {
            string[] found = Directory.GetFiles(info.resolvedPath, "TMP Essential Resources.unitypackage", SearchOption.AllDirectories);
            if (found.Length > 0)
            {
                AssetDatabase.ImportPackage(found[0], false);
                AssetDatabase.Refresh();
                return;
            }
        }

        if (!EditorApplication.ExecuteMenuItem("Window/TextMeshPro/Import TMP Essential Resources"))
            Debug.LogWarning("TMP Essential Resources не найдены: текст в сборке может не отображаться");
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

        AddText(MakeRect(root, "Заголовок", new Vector2(0.5f, 1f), new Vector2(0f, -150f), new Vector2(1200f, 140f)),
            "RePRO Royale", 96f, TextAlignmentOptions.Center);

        Button play = MakeButton(root, "Играть", new Vector2(0.5f, 0.5f), new Vector2(0f, 180f), new Vector2(560f, 100f), 44f);
        Button lan = MakeButton(root, "Игра по Wi-Fi", new Vector2(0.5f, 0.5f), new Vector2(0f, 60f), new Vector2(560f, 100f), 44f);
        Button about = MakeButton(root, "О игре", new Vector2(0.5f, 0.5f), new Vector2(0f, -60f), new Vector2(560f, 100f), 44f);
        Button quit = MakeButton(root, "Выход", new Vector2(0.5f, 0.5f), new Vector2(0f, -180f), new Vector2(560f, 100f), 44f);

        AddText(MakeRect(root, "Подпись чувствительности", new Vector2(0.5f, 0.5f), new Vector2(0f, -300f), new Vector2(800f, 50f)),
            "Чувствительность обзора", 34f, TextAlignmentOptions.Center);
        Slider sensitivity = MakeSlider(root, new Vector2(0f, -360f));

        RectTransform aboutPanel = MakePanel(root, "О игре: панель", PanelColor);
        TMP_Text aboutText = AddText(MakeRect(aboutPanel, "О игре: текст", new Vector2(0.5f, 0.5f), new Vector2(0f, 60f), new Vector2(1100f, 420f)),
            "", 40f, TextAlignmentOptions.Center);
        Button close = MakeButton(aboutPanel, "Закрыть", new Vector2(0.5f, 0.5f), new Vector2(0f, -260f), new Vector2(400f, 100f), 44f);
        aboutPanel.gameObject.SetActive(false);

        Wire(menu, "sensitivity", sensitivity);
        Wire(menu, "aboutPanel", aboutPanel.gameObject);
        Wire(menu, "aboutText", aboutText);

        AddClick(play, menu.Play);
        AddClick(lan, menu.OpenLan);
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

        TMP_Text hp = AddText(MakeRect(root, "Здоровье", new Vector2(0f, 1f), new Vector2(320f, -40f), new Vector2(600f, 50f)),
            "HP 100", 36f, TextAlignmentOptions.Left);
        TMP_Text alive = AddText(MakeRect(root, "Живые", new Vector2(0.5f, 1f), new Vector2(0f, -40f), new Vector2(1000f, 50f)),
            "", 30f, TextAlignmentOptions.Center);
        TMP_Text zoneText = AddText(MakeRect(root, "Зона: таймер", new Vector2(1f, 1f), new Vector2(-320f, -40f), new Vector2(600f, 50f)),
            "", 30f, TextAlignmentOptions.Right);
        TMP_Text ammo = AddText(MakeRect(root, "Патроны", new Vector2(1f, 0f), new Vector2(-270f, 435f), new Vector2(500f, 110f)),
            "", 32f, TextAlignmentOptions.Right);
        TMP_Text prompt = AddText(MakeRect(root, "Подсказка", new Vector2(0.5f, 0f), new Vector2(0f, 180f), new Vector2(1000f, 60f)),
            "", 34f, TextAlignmentOptions.Center);

        Button menuButton = MakeButton(root, "Меню", new Vector2(0f, 1f), new Vector2(110f, -110f), new Vector2(180f, 70f), 30f);
        AddClick(menuButton, hud.BackToMenu);

        // Огонь держат пальцем (HoldRelay), остальные кнопки — по нажатию.
        Button fire = MakeButton(root, "Огонь", new Vector2(1f, 0f), new Vector2(-150f, 250f), new Vector2(260f, 220f), 48f);
        fire.GetComponent<Image>().color = FireColor;
        fire.gameObject.AddComponent<HoldRelay>();

        string[] labels = { "Прицел", "Присед", "Прыжок", "Перезарядка", "Подобрать", "Оружие", "Рюкзак" };
        float[] xs = { -90f, -240f, -390f, -540f, -690f, -840f, -990f };
        Button[] row = new Button[labels.Length];
        for (int i = 0; i < labels.Length; i++)
            row[i] = MakeButton(root, labels[i], new Vector2(1f, 0f), new Vector2(xs[i], 70f), new Vector2(140f, 100f), 24f);
        AddClick(row[0], touch.OnAimButton);
        AddClick(row[1], touch.OnCrouchButton);
        AddClick(row[2], touch.OnJumpButton);
        AddClick(row[3], touch.OnReloadButton);
        AddClick(row[4], touch.OnPickupButton);
        AddClick(row[5], touch.OnSwitchWeaponButton);
        AddClick(row[6], inventory.TogglePanel);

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

    private static Slider MakeSlider(Transform parent, Vector2 pos)
    {
        RectTransform root = MakeRect(parent, "Чувствительность", new Vector2(0.5f, 0.5f), pos, new Vector2(560f, 40f));
        root.gameObject.AddComponent<Image>().color = new Color(0.25f, 0.25f, 0.30f, 1f);
        Slider slider = root.gameObject.AddComponent<Slider>();

        RectTransform area = MakeFill(root, "Область");
        area.offsetMin = new Vector2(10f, 0f);
        area.offsetMax = new Vector2(-10f, 0f);

        RectTransform fill = MakeFill(area, "Заполнение");
        fill.anchorMax = new Vector2(0f, 1f);
        fill.gameObject.AddComponent<Image>().color = AccentColor;

        RectTransform handleArea = MakeFill(root, "Ползунок");
        handleArea.offsetMin = new Vector2(10f, 0f);
        handleArea.offsetMax = new Vector2(-10f, 0f);
        RectTransform handle = MakeRect(handleArea, "Ручка", new Vector2(0.5f, 0.5f), Vector2.zero, new Vector2(28f, 52f));
        Image handleImage = handle.gameObject.AddComponent<Image>();
        handleImage.color = Color.white;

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
