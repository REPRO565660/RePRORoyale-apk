using UnityEngine;

/// Живой фон главного меню: отряд у дома на закате, камера медленно плывёт.
public class MenuStage : MonoBehaviour
{
    private Camera cam;
    private float time;

    private void Start()
    {
        cam = Camera.main;
        Build(transform);
        if (cam == null) return;
        cam.nearClipPlane = 0.05f;
        cam.farClipPlane = 1100f;
        cam.gameObject.AddComponent<MenuGrade>();
        GraphicsTuning.Apply(cam);
        Move();
        Sfx.Music("wind", 0.4f, true);
    }

    public static void Build(Transform root)
    {
        ArtLib.Load();
        WorldArt.ApplyLighting();
        var rnd = new System.Random(5);
        var pois = new System.Collections.Generic.List<Vector3> { new Vector3(4f, 0f, 14f) };
        WorldArt.Ground(root, 400f, pois, 4);
        WorldArt.House(root, new Vector3(8.5f, 0f, 17f), new Vector3(8f, 6.4f, 7f), new System.Random(12));
        WorldArt.House(root, new Vector3(-7f, 0f, 27f), new Vector3(7f, 4.2f, 6f), new System.Random(3));
        WorldArt.Container(root, new Vector3(-6.5f, 0f, 12f), Quaternion.Euler(0f, 24f, 0f), 1);
        WorldArt.Cover(root, new Vector3(5.6f, 0f, 7.6f), new Vector3(1.3f, 1.2f, 1.3f), new System.Random(1));
        Material bags = ArtLib.Lit("canvas", "canvas_d", "canvas_n", new Color(0.92f, 0.88f, 0.76f), 0.08f);
        WorldArt.Prop("sandbags", bags, root, new Vector3(1.4f, 0f, 8.2f), Quaternion.Euler(0f, -14f, 0f), new Vector3(2.6f, 1.1f, 0.8f));
        for (int i = 0; i < 46; i++)
        {
            float a = (float)rnd.NextDouble() * 6.28f, r = 24f + (float)rnd.NextDouble() * 60f;
            WorldArt.Tree(root, new Vector3(Mathf.Cos(a) * r, 0f, Mathf.Sin(a) * r + 14f), rnd);
        }
        for (int i = 0; i < 14; i++)
            WorldArt.Bush(root, new Vector3((float)rnd.NextDouble() * 26f - 13f, 0f, 9f + (float)rnd.NextDouble() * 16f), i * 47f, 1.1f);

        Soldier(root, "green", "rifle", new Vector3(0.9f, 0f, 5.0f), 196f, false);
        Soldier(root, "tan", "sniper", new Vector3(2.5f, 0f, 6.3f), 170f, true);
        Soldier(root, "black", "shotgun", new Vector3(-0.8f, 0f, 6.6f), 214f, false);
        GrassField g = root.gameObject.AddComponent<GrassField>();
        g.Half = 190f;
        g.Bare = null;
    }

    private static void Soldier(Transform root, string theme, string weapon, Vector3 pos, float yaw, bool crouch)
    {
        var go = new GameObject("Боец " + theme);
        go.transform.SetParent(root, false);
        go.transform.SetPositionAndRotation(pos, Quaternion.Euler(0f, yaw, 0f));
        SoldierModel m = SoldierModel.Attach(go, go.AddComponent<Health>(), theme);
        m.SetWeapon(weapon);
        m.Crouching = crouch;
        for (int i = 0; i < 40; i++) m.Tick(0.03f);
    }

    private void LateUpdate()
    {
        time += Time.unscaledDeltaTime;
        if (cam != null) Move();
    }

    private void Move() => Place(cam, time);

    public static void Place(Camera cam, float time)
    {
        float a = Mathf.Sin(time * 0.11f);
        Vector3 p = new Vector3(-0.9f + a * 0.9f, 1.32f + 0.08f * Mathf.Sin(time * 0.23f), 0.9f + 0.35f * Mathf.Cos(time * 0.11f));
        cam.transform.position = p;
        cam.transform.rotation = Quaternion.LookRotation(new Vector3(-0.15f, 1.28f, 6f) - p);
        cam.fieldOfView = 43f;
    }
}

/// Цветокоррекция кадра в меню
public class MenuGrade : MonoBehaviour
{
    private Material grade;

    private void Awake()
    {
        Shader s = Resources.Load<Shader>("Shaders/ReproGrade");
        if (s != null && s.isSupported) grade = new Material(s);
    }

    private void OnRenderImage(RenderTexture src, RenderTexture dst)
    {
        if (grade != null) Graphics.Blit(src, dst, grade);
        else Graphics.Blit(src, dst);
    }
}
