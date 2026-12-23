using System.Collections;
using UnityEngine;

/// Кино в игре: облёт острова в начале, камера после гибели и победы, замедление, цветокоррекция кадра.
[RequireComponent(typeof(ThirdPersonCamera))]
public class Cinematics : MonoBehaviour
{
    public const float IntroLength = 7.5f;

    public static Cinematics Instance { get; private set; }

    private ThirdPersonCamera rig;
    private Camera cam;
    private Material grade;
    private float damage;
    private float grey;
    private bool skip;

    public bool GradeEnabled = true;
    public bool Bloom = true;

    private void Awake()
    {
        Instance = this;
        rig = GetComponent<ThirdPersonCamera>();
        cam = GetComponent<Camera>();
        cam.nearClipPlane = 0.05f;
        cam.farClipPlane = 1100f;
        grade = Grade.Create();
        Health.AnyDamage += OnDamage;
        GraphicsTuning.Apply(cam);
    }

    private void OnDestroy()
    {
        Health.AnyDamage -= OnDamage;
        Time.timeScale = 1f;
        Time.fixedDeltaTime = 0.02f;
        if (Instance == this) Instance = null;
    }

    private void OnDamage(Health victim, float amount, BodyPart part, Health attacker)
    {
        MatchManager m = MatchManager.Instance;
        if (m == null || m.Player == null || victim != m.Player.Health) return;
        // Зона бьёт каждый кадр понемногу: экран краснеет ровно, а не заливается целиком
        if (part == BodyPart.Zone) { damage = Mathf.Max(damage, 0.4f); return; }
        damage = Mathf.Min(1f, damage + 0.25f + amount * 0.012f);
        rig.Shake(0.45f);
    }

    private void Update()
    {
        MatchManager m = MatchManager.Instance;
        float low = 0f;
        if (m != null && m.Player != null && m.Player.IsAlive)
            low = Mathf.InverseLerp(35f, 5f, m.Player.Health.CurrentHealth) * (0.45f + 0.12f * Mathf.Sin(Time.unscaledTime * 6f));
        damage = Mathf.MoveTowards(damage, 0f, Time.unscaledDeltaTime * 0.9f);
        foreach (Touch t in Input.touches)
            if (t.phase == TouchPhase.Began) skip = true;
        if (Input.GetMouseButtonDown(0) || PadInput.Down(PadAction.Jump)) skip = true;
        if (grade == null) return;
        grade.SetFloat("_Damage", Mathf.Max(damage, low));
        grade.SetFloat("_Grey", grey);
    }

    private void OnRenderImage(RenderTexture src, RenderTexture dst)
    {
        if (grade != null && GradeEnabled) Grade.Blit(src, dst, grade, Bloom);
        else Graphics.Blit(src, dst);
    }

    /// Облёт: вид на ближайшую точку, низкий пролёт, посадка в глаза бойца
    public IEnumerator Intro(Transform player, Vector3 poi)
    {
        rig.Cinematic = true;
        skip = false;
        CombatHud.Letterbox(true);
        CombatHud.Title("RePRO ROYALE", "Остров. Выживет один.");
        Sfx.Music("intro", 0.75f, false);

        Vector3 p = player.position;
        Vector3 to = poi - p;
        to.y = 0f;
        Vector3 dir = to.sqrMagnitude > 1f ? to.normalized : Vector3.forward;
        Vector3 side = Vector3.Cross(Vector3.up, dir);
        Vector3 a0 = poi - dir * 70f + side * 46f + Vector3.up * 34f, a1 = poi - dir * 52f + side * 10f + Vector3.up * 17f;
        float t = 0f;
        const float cut = 3.4f;
        while (t < cut && !skip)
        {
            t += Time.unscaledDeltaTime;
            float k = Mathf.SmoothStep(0f, 1f, t / cut);
            transform.position = Vector3.Lerp(a0, a1, k);
            transform.rotation = Quaternion.LookRotation(poi + Vector3.up * 4f - transform.position);
            cam.fieldOfView = Mathf.Lerp(42f, 50f, k);
            yield return null;
        }

        CombatHud.Title("", "");
        t = 0f;
        const float fly = IntroLength - cut;
        while (t < fly && !skip)
        {
            t += Time.unscaledDeltaTime;
            float k = Mathf.SmoothStep(0f, 1f, Mathf.Clamp01(t / fly));
            Vector3 f = player.forward, r = player.right;
            Vector3 eye = player.position + Vector3.up * 1.62f;
            // Дуга вокруг бойца: лицо, плечо, глаза
            float ang = Mathf.Lerp(205f, 0f, k) * Mathf.Deg2Rad;
            float dist = Mathf.Lerp(3.4f, 0.02f, Mathf.Pow(k, 2.4f));
            Vector3 pos = eye + (-f * Mathf.Cos(ang) + r * Mathf.Sin(ang)) * dist + Vector3.up * Mathf.Lerp(-0.45f, 0f, k);
            Quaternion look = Quaternion.LookRotation(eye - Vector3.up * 0.18f - pos);
            transform.position = Free(eye, pos);
            transform.rotation = Quaternion.Slerp(look, Quaternion.LookRotation(f), Mathf.SmoothStep(0f, 1f, Mathf.InverseLerp(0.72f, 1f, k)));
            cam.fieldOfView = Mathf.Lerp(38f, 70f, k);
            yield return null;
        }
        CombatHud.Title("", "");
        CombatHud.Letterbox(false);
        rig.Cinematic = false;
    }

    /// Гибель или победа: камера отъезжает и кружит, время замедляется (в игре по Wi-Fi — нет)
    public IEnumerator Finale(Transform player, bool won)
    {
        rig.Cinematic = true;
        CombatHud.Letterbox(true);
        Sfx.Music(won ? "win" : "lose", 0.9f, false);
        bool slow = !NetSession.Active;
        float t = 0f, start = transform.eulerAngles.y + (won ? 180f : 0f);
        cam.fieldOfView = 50f;
        while (player != null)
        {
            t += Time.unscaledDeltaTime;
            float k = Mathf.SmoothStep(0f, 1f, Mathf.Clamp01(t / 2.6f));
            if (slow)
            {
                Time.timeScale = Mathf.Lerp(0.28f, 1f, Mathf.InverseLerp(1.6f, 3.2f, t));
                Time.fixedDeltaTime = 0.02f * Time.timeScale;
            }
            grey = won ? 0f : 0.85f * k;
            Vector3 c = player.position + Vector3.up * (won ? 1.25f : 0.5f);
            Quaternion q = Quaternion.Euler(won ? 6f : Mathf.Lerp(12f, 38f, k), start + t * 11f, 0f);
            Vector3 pos = c - q * Vector3.forward * Mathf.Lerp(1.2f, won ? 3.1f : 4.4f, k);
            transform.position = Free(c, pos);
            transform.rotation = Quaternion.LookRotation(c - transform.position);
            yield return null;
        }
    }

    /// Не даёт камере зайти в стену
    private static Vector3 Free(Vector3 from, Vector3 to)
    {
        Vector3 d = to - from;
        float len = d.magnitude;
        if (len < 0.05f) return to;
        d /= len;
        foreach (RaycastHit h in Physics.SphereCastAll(from, 0.15f, d, len, ~0, QueryTriggerInteraction.Ignore))
            if (h.collider.GetComponentInParent<Health>() == null && h.distance > 0f) len = Mathf.Min(len, h.distance);
        return from + d * len;
    }
}

/// Качество картинки: подбирается по скорости телефона. Начинает с высокого и снижает, если кадров мало.
public class GraphicsTuning : MonoBehaviour
{
    private int level = 2;
    private float time;
    private int frames;
    private int slow;

    public static void Apply(Camera cam)
    {
        QualitySettings.vSyncCount = 0;
        Application.targetFrameRate = GameSettings.Fps;
        Screen.sleepTimeout = SleepTimeout.NeverSleep;
        cam.allowHDR = true;
        cam.allowMSAA = true;
        cam.gameObject.AddComponent<GraphicsTuning>().Choose();
    }

    /// Качество поменяли в настройках
    public static void Refresh()
    {
        GraphicsTuning g = FindObjectOfType<GraphicsTuning>();
        if (g != null) g.Choose();
    }

    private static bool Auto => GameSettings.Quality == 0;

    private void Choose()
    {
        time = 0f;
        frames = slow = 0;
        Set(Auto ? GameSettings.AutoLevel : GameSettings.Quality - 1);
    }

    private static int nativeWidth, nativeHeight;

    /// На экранах 2K и 4K рисуем в 1080p, на слабых телефонах — ещё мельче: меньше нагрев, выше скорость
    private static void Resolution(int lines)
    {
        if (!Application.isMobilePlatform) return;
        if (nativeHeight == 0) { nativeWidth = Screen.width; nativeHeight = Screen.height; }
        int h = Mathf.Min(lines, nativeHeight);
        if (Screen.height != h) Screen.SetResolution(Mathf.RoundToInt(nativeWidth * (float)h / nativeHeight), h, true);
    }

    public void Set(int value)
    {
        level = Mathf.Clamp(value, 0, 2);
        Resolution(level == 2 ? 1080 : level == 1 ? 900 : 720);
        QualitySettings.shadows = level == 0 ? ShadowQuality.HardOnly : ShadowQuality.All;
        QualitySettings.shadowResolution = level == 2 ? ShadowResolution.High : ShadowResolution.Medium;
        QualitySettings.shadowCascades = level == 2 ? 2 : 1;
        QualitySettings.shadowDistance = level == 2 ? 75f : level == 1 ? 48f : 28f;
        QualitySettings.antiAliasing = level == 2 ? 4 : level == 1 ? 2 : 0;
        QualitySettings.anisotropicFiltering = level > 0 ? AnisotropicFiltering.Enable : AnisotropicFiltering.Disable;
        QualitySettings.lodBias = level == 2 ? 1.5f : level == 1 ? 1.1f : 0.8f;
        QualitySettings.pixelLightCount = 1;
        GrassField.Radius = level == 2 ? 30f : level == 1 ? 21f : 13f;
        Cinematics c = GetComponent<Cinematics>();
        if (c != null) c.Bloom = level > 0;
    }

    private void Update()
    {
        if (!Auto || level == 0 || Time.timeScale < 0.9f) return;
        time += Time.unscaledDeltaTime;
        frames++;
        if (time < 3f) return;
        float fps = frames / time;
        time = 0f;
        frames = 0;
        slow = fps < Mathf.Min(38f, GameSettings.Fps * 0.8f) ? slow + 1 : 0;
        if (slow < 2) return;
        slow = 0;
        Set(level - 1);
        GameSettings.AutoLevel = level;
    }
}
