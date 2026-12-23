using System.IO;
using UnityEditor;
using UnityEditor.SceneManagement;
using UnityEngine;
using Object = UnityEngine.Object;

/// Снимки игры для проверки без телефона: собирает остров и бойцов прямо в редакторе,
/// рисует кадры и печатает их в журнал сборки (JPEG в base64). Включается файлом .preview в корне проекта.
public static class PreviewShots
{
    private const int W = 1120, H = 504;

    public static bool Requested => File.Exists(Path.Combine(Path.GetDirectoryName(Application.dataPath), ".preview"));

    public static void Run()
    {
        try
        {
            Island();
            Menu();
        }
        catch (System.Exception e)
        {
            Debug.LogError("PREVIEW-FAIL " + e);
        }
    }

    private static Camera Begin()
    {
        EditorSceneManager.NewScene(NewSceneSetup.DefaultGameObjects, NewSceneMode.Single);
        ArtLib.Load();
        WorldArt.ApplyLighting();
        RenderSettings.skybox = WorldArt.SkyMaterial();
        QualitySettings.shadows = ShadowQuality.All;
        QualitySettings.shadowDistance = 75f;
        QualitySettings.shadowResolution = ShadowResolution.High;
        QualitySettings.shadowCascades = 2;
        QualitySettings.lodBias = 1.5f;
        QualitySettings.skinWeights = SkinWeights.FourBones;
        GrassField.Radius = 30f;
        Camera cam = Camera.main;
        cam.allowHDR = true;
        cam.nearClipPlane = 0.05f;
        cam.farClipPlane = 1100f;
        return cam;
    }

    private static void Island()
    {
        Camera cam = Begin();
        IslandBuilder island = new GameObject("Остров").AddComponent<IslandBuilder>();
        var watch = System.Diagnostics.Stopwatch.StartNew();
        island.Build();
        Debug.Log("PREVIEW-INFO остров собран за " + watch.ElapsedMilliseconds + " мс, точек появления " + island.SpawnPoints.Count
            + ", рендереров " + Object.FindObjectsOfType<Renderer>().Length);
        GrassField grass = island.GetComponent<GrassField>();

        Vector3 poi = island.PoiCenters[0];
        Shot(cam, grass, "1-wide", poi + new Vector3(-52f, 17f, -44f), poi + Vector3.up * 3f, 50f);

        // Бойцы в разных позах на открытом месте
        Vector3 c = Open(poi, 16f, 40f);
        SoldierModel a = Soldier("tan", "rifle", c + new Vector3(-1.5f, 0f, 0f), 165f);
        a.Aiming = true;
        SoldierModel b = Soldier("black", "sniper", c + new Vector3(0f, 0f, 0.8f), 190f);
        b.Crouching = true;
        b.Aiming = true;
        SoldierModel d = Soldier("green", "rifle", c + new Vector3(1.5f, 0f, 0.2f), 205f);
        SoldierModel e = Soldier("tan", "pistol", c + new Vector3(3f, 0f, 1f), 200f);
        e.Aiming = true;
        SoldierModel dead = Soldier("black", "shotgun", c + new Vector3(-3.4f, 0f, 1.6f), 120f);
        foreach (SoldierModel m in new[] { a, b, d, e, dead })
            for (int i = 0; i < 40; i++) m.Tick(0.03f);
        dead.Die();
        for (int i = 0; i < 60; i++) dead.Tick(0.03f);
        Shot(cam, grass, "2-squad", c + new Vector3(0.3f, 1.35f, -4.6f), c + new Vector3(0.1f, 1.0f, 0.5f), 48f);
        Shot(cam, grass, "3-face", c + new Vector3(1.0f, 1.62f, -1.25f), c + new Vector3(1.5f, 1.45f, 0.2f), 42f);

        // Вид от первого лица: бот впереди
        cam.fieldOfView = 70f;
        Vector3 eye = c + new Vector3(-1f, 1.62f, -11f);
        cam.transform.SetPositionAndRotation(eye, Quaternion.LookRotation(c + new Vector3(0.2f, 1.2f, 0f) - eye));
        ViewModel vm = ViewModel.Create(cam);
        var hands = new GameObject("Руки: данные");
        hands.AddComponent<Health>();
        foreach (string id in new[] { "rifle", "pistol", "sniper", "shotgun" })
        {
            Weapon w = Holder(id);
            for (int i = 0; i < 40; i++) vm.Tick(0.03f, w, false, Vector3.zero, true, Vector2.zero);
            if (id == "rifle" || id == "pistol") Shot(cam, grass, "4-fp-" + id, cam.transform.position, cam.transform.position + cam.transform.forward, 70f);
            if (id != "rifle") continue;
            cam.fieldOfView = 48f;
            for (int i = 0; i < 40; i++) vm.Tick(0.03f, w, true, Vector3.zero, true, Vector2.zero);
            Shot(cam, grass, "5-ads-" + id, cam.transform.position, cam.transform.position + cam.transform.forward, 48f);
            cam.fieldOfView = 70f;
        }
        vm.Show(false);
        Vector3 street = Roads.Streets(0)[0];
        Shot(cam, grass, "6-street", poi + street * 46f + Vector3.up * 1.7f, poi + Vector3.up * 2.4f, 62f);
        Vector3 wood = island.PoiCenters[3];
        Shot(cam, grass, "7-forest", wood + new Vector3(-20f, 1.7f, -30f), wood + Vector3.up * 3f, 60f);
        Vector3 port = island.PoiCenters[1];
        Shot(cam, grass, "8-port", port + Roads.Streets(1)[0] * 40f + Vector3.up * 1.7f, port + Vector3.up * 2.4f, 62f);
    }

    /// Главный экран из готовой сцены: холст переводится в режим камеры, чтобы попасть в снимок
    private static void Menu()
    {
        EditorSceneManager.OpenScene("Assets/Scenes/MainMenu.unity", OpenSceneMode.Single);
        Camera cam = Camera.main;
        Canvas canvas = Object.FindObjectOfType<Canvas>();
        cam.cullingMask = ~0;
        canvas.renderMode = RenderMode.ScreenSpaceCamera;
        canvas.worldCamera = cam;
        canvas.planeDistance = 1f;
        var rt = new RenderTexture(W, H, 24, RenderTextureFormat.ARGB32, RenderTextureReadWrite.sRGB) { antiAliasing = 4 };
        cam.targetTexture = rt;
        var scaler = canvas.GetComponent<UnityEngine.UI.CanvasScaler>();
        scaler.enabled = false;
        scaler.enabled = true;       // пересчитать масштаб под размер снимка
        Canvas.ForceUpdateCanvases();
        canvas.GetComponent<MenuScreen>().Preview(6f);
        Canvas.ForceUpdateCanvases();
        cam.Render();
        cam.Render();
        cam.targetTexture = null;
        Print(rt, "9-menu");
        Object.DestroyImmediate(rt);
    }

    /// Оружие с нужным предметом, как у игрока
    private static Weapon Holder(string id)
    {
        var go = new GameObject("Держатель " + id);
        go.AddComponent<Health>();
        Inventory inv = go.AddComponent<Inventory>();
        inv.Weapons[0] = new ItemInstance(ItemCatalog.ById(id), Rarity.Common);
        Weapon w = go.AddComponent<Weapon>();
        w.Bind();
        return w;
    }

    private static Vector3 Open(Vector3 around, float from, float to)
    {
        for (int i = 0; i < 400; i++)
        {
            float a = i * 2.4f, r = Mathf.Lerp(from, to, i / 400f);
            Vector3 p = around + new Vector3(Mathf.Cos(a) * r, 0f, Mathf.Sin(a) * r);
            if (!Physics.CheckBox(p + new Vector3(0f, 1.6f, -4f), new Vector3(5f, 1.3f, 8f))) return p;
        }
        return around + Vector3.right * to;
    }

    private static SoldierModel Soldier(string theme, string weapon, Vector3 pos, float yaw)
    {
        var go = new GameObject("Боец " + theme);
        go.transform.SetPositionAndRotation(pos, Quaternion.Euler(0f, yaw, 0f));
        SoldierModel m = SoldierModel.Attach(go, go.AddComponent<Health>(), theme);
        m.SetWeapon(weapon);
        return m;
    }

    private static void Shot(Camera cam, GrassField grass, string name, Vector3 from, Vector3 look, float fov)
    {
        cam.transform.position = from;
        cam.transform.rotation = Quaternion.LookRotation(look - from);
        cam.fieldOfView = fov;
        var hdr = new RenderTexture(W, H, 24, RenderTextureFormat.DefaultHDR) { antiAliasing = 4 };
        var ldr = new RenderTexture(W, H, 0, RenderTextureFormat.ARGB32, RenderTextureReadWrite.sRGB);
        GameObject turf = grass != null ? grass.Spawn(from) : null;
        cam.targetTexture = hdr;
        cam.Render();
        cam.targetTexture = null;
        var resolved = new RenderTexture(W, H, 0, RenderTextureFormat.DefaultHDR);
        Graphics.Blit(hdr, resolved);
        if (turf != null) Object.DestroyImmediate(turf);
        Grade.Blit(resolved, ldr, Grade.Create(), true);

        Print(ldr, name);
        Object.DestroyImmediate(hdr);
        Object.DestroyImmediate(ldr);
        Object.DestroyImmediate(resolved);
    }

    private static void Print(RenderTexture rt, string name)
    {
        Debug.Log("PREVIEW-INFO " + name + " готов на " + EditorApplication.timeSinceStartup.ToString("0") + " с");
        RenderTexture.active = rt;
        var tex = new Texture2D(W, H, TextureFormat.RGB24, false);
        tex.ReadPixels(new Rect(0, 0, W, H), 0, 0);
        tex.Apply();
        RenderTexture.active = null;
        string b64 = System.Convert.ToBase64String(ImageConversion.EncodeToJPG(tex, 86));
        const int part = 6000;
        int n = (b64.Length + part - 1) / part;
        for (int i = 0; i < n; i++)
            System.Console.WriteLine("@@SHOT " + name + " " + i + " " + n + " " + b64.Substring(i * part, Mathf.Min(part, b64.Length - i * part)));
        Object.DestroyImmediate(tex);
    }
}
