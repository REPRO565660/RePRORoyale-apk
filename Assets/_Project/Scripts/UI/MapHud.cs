using System.Collections.Generic;
using TMPro;
using UnityEngine;
using UnityEngine.UI;

/// Карта в бою: мини-карта в углу и большая карта по касанию или кнопке геймпада. Север всегда сверху.
/// Соперников карта не показывает: их надо искать самому.
public class MapHud : MonoBehaviour
{
    private const float MiniSize = 236f, MiniHalf = 105f;      // размер на экране; сколько метров видно в каждую сторону
    private const float BigSize = 900f;

    private static MapHud instance;

    private MatchManager match;
    private RawImage miniMap;
    private MapLines miniLines, bigLines;
    private GameObject big;
    private TMP_Text zoneText;

    public static bool IsOpen => instance != null && instance.big != null && instance.big.activeSelf;

    public static void Toggle()
    {
        if (instance != null) instance.Show(!IsOpen);
    }

    /// battle — слой боя (скрыт в заставках), canvas — слой окон
    public static MapHud Create(RectTransform battle, Transform canvas, MatchManager match)
    {
        MapHud h = canvas.gameObject.AddComponent<MapHud>();
        instance = h;
        h.match = match;
        h.BuildMini(battle);
        h.BuildBig(canvas);
        return h;
    }

    private void OnDestroy()
    {
        if (instance == this) instance = null;
    }

    private void Show(bool on)
    {
        if (on && (match == null || match.Player == null || !match.Player.IsAlive || match.Intro)) return;
        big.SetActive(on);
        if (on) big.transform.SetAsLastSibling();
    }

    private void BuildMini(RectTransform battle)
    {
        RectTransform frame = CombatHud.Rect(battle, "Мини-карта", new Vector2(0f, 1f), Vector2.one * (MiniSize + 6f), new Vector2(152f + MiniSize * 0.5f, -22f - MiniSize * 0.5f));
        Own(frame);
        Image back = CombatHud.Img(frame, null, new Color(0.02f, 0.03f, 0.04f, 0.85f));
        back.raycastTarget = true;
        Button open = frame.gameObject.AddComponent<Button>();
        open.onClick.AddListener(Toggle);
        TouchOnly(open);
        RectTransform view = CombatHud.Rect(frame, "Вид", new Vector2(0.5f, 0.5f), Vector2.one * MiniSize, Vector2.zero);
        view.gameObject.AddComponent<RectMask2D>();
        miniMap = Picture(view, MiniSize);
        miniLines = Lines(view, MiniSize);
        miniLines.Half = MiniHalf;
        miniLines.Arrow = 13f;
        TMP_Text north = CombatHud.Text(frame, "Север", new Vector2(0.5f, 1f), new Vector2(40f, 28f), new Vector2(0f, -17f), 20f, TextAlignmentOptions.Center);
        north.text = "С";
    }

    private void BuildBig(Transform canvas)
    {
        RectTransform root = CombatHud.Rect(canvas, "Карта", Vector2.zero, Vector2.zero, Vector2.zero);
        root.anchorMax = Vector2.one;
        root.offsetMin = root.offsetMax = Vector2.zero;
        Own(root);
        Image shade = CombatHud.Img(root, null, new Color(0.01f, 0.015f, 0.02f, 0.82f));
        shade.raycastTarget = true;
        root.gameObject.AddComponent<Button>().onClick.AddListener(Toggle);      // касание где угодно закрывает карту

        RectTransform frame = CombatHud.Rect(root, "Рамка", new Vector2(0.5f, 0.5f), Vector2.one * (BigSize + 8f), Vector2.zero);
        CombatHud.Img(frame, null, new Color(0.75f, 0.78f, 0.80f, 0.55f));
        RectTransform view = CombatHud.Rect(frame, "Вид", new Vector2(0.5f, 0.5f), Vector2.one * BigSize, Vector2.zero);
        view.gameObject.AddComponent<RectMask2D>();
        Picture(view, BigSize);

        // Сетка по 100 метров с буквами и цифрами
        for (int i = 0; i < 10; i++)
        {
            float at = (i / 10f - 0.5f) * BigSize;
            if (i > 0)
            {
                CombatHud.Img(CombatHud.Rect(view, "Сетка", new Vector2(0.5f, 0.5f), new Vector2(1.5f, BigSize), new Vector2(at, 0f)), null, new Color(1f, 1f, 1f, 0.16f));
                CombatHud.Img(CombatHud.Rect(view, "Сетка", new Vector2(0.5f, 0.5f), new Vector2(BigSize, 1.5f), new Vector2(0f, at)), null, new Color(1f, 1f, 1f, 0.16f));
            }
            float mid = at + BigSize * 0.05f;
            Mark(frame, ((char)('A' + i)).ToString(), new Vector2(mid, BigSize * 0.5f - 16f), 20f, 0.6f);
            Mark(frame, (i + 1).ToString(), new Vector2(-BigSize * 0.5f + 16f, -mid), 20f, 0.6f);
        }
        bigLines = Lines(view, BigSize);
        bigLines.Arrow = 17f;

        List<Vector3> pois = match.Pois;
        for (int i = 0; i < pois.Count; i++)
        {
            Vector2 p = new Vector2(pois[i].x, pois[i].z) / MapArt.Size * BigSize;
            Mark(frame, IslandBuilder.PoiNames[i].ToUpperInvariant(), p + new Vector2(1.5f, -1.5f), 27f, 0.9f).color = new Color(0f, 0f, 0f, 0.9f);
            Mark(frame, IslandBuilder.PoiNames[i].ToUpperInvariant(), p, 27f, 1f);
        }
        zoneText = CombatHud.Text(root, "Зона", new Vector2(0.5f, 0.5f), new Vector2(300f, 420f), new Vector2(BigSize * 0.5f + 172f, 0f), 26f, TextAlignmentOptions.Left);
        big = root.gameObject;
        big.SetActive(false);
    }

    /// Кнопка только для пальца: крестовина геймпада из открытого окна на неё не уходит
    internal static void TouchOnly(Button b) => b.navigation = new Navigation { mode = Navigation.Mode.None };

    /// Отдельный слой: движение карты не перестраивает остальной интерфейс
    internal static void Own(RectTransform r)
    {
        r.gameObject.AddComponent<Canvas>();
        r.gameObject.AddComponent<GraphicRaycaster>();
    }

    private static TMP_Text Mark(Transform parent, string text, Vector2 at, float font, float alpha)
    {
        TMP_Text t = CombatHud.Text(parent, "Подпись", new Vector2(0.5f, 0.5f), new Vector2(260f, 40f), at, font, TextAlignmentOptions.Center);
        t.text = text;
        t.color = new Color(1f, 1f, 1f, alpha);
        return t;
    }

    private static RawImage Picture(RectTransform view, float side)
    {
        RawImage r = CombatHud.Rect(view, "Снимок", new Vector2(0.5f, 0.5f), Vector2.one * side, Vector2.zero).gameObject.AddComponent<RawImage>();
        r.texture = MapArt.Map;
        r.raycastTarget = false;
        return r;
    }

    private static MapLines Lines(RectTransform view, float side)
    {
        MapLines l = CombatHud.Rect(view, "Отметки", new Vector2(0.5f, 0.5f), Vector2.one * side, Vector2.zero).gameObject.AddComponent<MapLines>();
        l.raycastTarget = false;
        l.Half = MapArt.Size * 0.5f;
        return l;
    }

    private void LateUpdate()
    {
        ThirdPersonController p = match != null ? match.Player : null;
        SafeZone zone = SafeZone.Instance;
        if (p == null || zone == null) return;
        Vector3 at = p.transform.position;
        var me = new Vector2(at.x, at.z);

        if (miniLines.isActiveAndEnabled)
        {
            float span = MiniHalf * 2f / MapArt.Size;
            miniMap.uvRect = new UnityEngine.Rect(me.x / MapArt.Size + 0.5f - span * 0.5f, me.y / MapArt.Size + 0.5f - span * 0.5f, span, span);
            miniLines.Center = me;
            miniLines.Foes = DevMode.Reveal ? match.Entities : null;
            miniLines.Set(me, p.transform.eulerAngles.y, zone);
        }
        if (!big.activeSelf) return;
        if (!p.IsAlive || match.Finished) { Show(false); return; }
        bigLines.Foes = DevMode.Reveal ? match.Entities : null;
        bigLines.Set(me, p.transform.eulerAngles.y, zone);
        float outside = Vector2.Distance(me, new Vector2(zone.NextCenter.x, zone.NextCenter.z)) - zone.NextRadius;
        zoneText.text = $"<color=#5cc8ff>—</color> зона сейчас\n— следующая зона\n\nСужение через {Mathf.CeilToInt(zone.TimeLeft)} с\n"
            + (outside > 0f ? $"<color=#ffb14a>До новой зоны {Mathf.CeilToInt(outside)} м</color>" : "Вы в новой зоне")
            + "\n\n<size=80%>Клетка — 100 м\nКоснитесь, чтобы закрыть</size>";
    }
}

/// Отметки на карте: круги зоны, путь к ней, взгляд и стрелка игрока. Рисуются сеткой, поэтому чёткие в любом размере.
public class MapLines : MaskableGraphic
{
    public Vector2 Center;          // метры: что в середине карты
    public float Half = 500f;       // метров от середины до края
    public float Arrow = 14f;

    public List<Health> Foes;       // режим разработчика: показать ботов

    private Vector2 me, zoneAt, nextAt;
    private float yaw, zoneR, nextR;

    public void Set(Vector2 player, float playerYaw, SafeZone zone)
    {
        me = player;
        yaw = playerYaw;
        zoneAt = new Vector2(zone.Center.x, zone.Center.z);
        zoneR = zone.Radius;
        nextAt = new Vector2(zone.NextCenter.x, zone.NextCenter.z);
        nextR = zone.NextRadius;
        SetVerticesDirty();
    }

    protected override void OnPopulateMesh(VertexHelper vh)
    {
        vh.Clear();
        if (zoneR <= 0f) return;
        // За зоной карта синеет: туда идти опасно
        Ring(vh, zoneAt, zoneR, zoneR + 3000f, new Color(0.10f, 0.32f, 0.75f, 0.34f), new Color(0.10f, 0.32f, 0.75f, 0.34f), 96);
        Circle(vh, zoneAt, zoneR, 3f, new Color(0.36f, 0.80f, 1f, 1f));
        if (nextR > 0f)
        {
            Circle(vh, nextAt, nextR, 2.4f, Color.white);
            Vector2 d = nextAt - me;
            float len = d.magnitude;
            if (len > nextR) Line(vh, P(me), P(me + d * ((len - nextR) / len)), 2f, new Color(1f, 1f, 1f, 0.75f));
        }

        if (Foes != null)
        {
            float dot = Arrow * 0.42f * Half / (rectTransform.rect.width * 0.5f);
            foreach (Health h in Foes)
            {
                if (h == null || h.IsHuman || h.IsDead) continue;
                Vector3 at = h.transform.position;
                Ring(vh, new Vector2(at.x, at.z), 0f, dot, new Color(1f, 0.25f, 0.18f, 1f), new Color(1f, 0.25f, 0.18f, 1f), 10);
            }
        }

        Vector2 c = P(me);
        // Взгляд: светлый сектор
        const int n = 8;
        int start = vh.currentVertCount;
        Vert(vh, c, new Color(1f, 1f, 1f, 0.42f));
        for (int i = 0; i <= n; i++) Vert(vh, c + Dir(yaw - 35f + 70f * i / n) * Arrow * 4.2f, new Color(1f, 1f, 1f, 0f));
        for (int i = 0; i < n; i++) vh.AddTriangle(start, start + 1 + i, start + 2 + i);
        Pointer(vh, c, Arrow * 1.32f, new Color(0f, 0f, 0f, 0.85f));
        Pointer(vh, c, Arrow, new Color(1f, 0.76f, 0.22f, 1f));
    }

    private void Pointer(VertexHelper vh, Vector2 c, float s, Color col)
    {
        int i = vh.currentVertCount;
        Vert(vh, c + Dir(yaw) * s, col);
        Vert(vh, c + Dir(yaw + 140f) * s * 0.92f, col);
        Vert(vh, c - Dir(yaw) * s * 0.35f, col);
        Vert(vh, c + Dir(yaw - 140f) * s * 0.92f, col);
        vh.AddTriangle(i, i + 1, i + 2);
        vh.AddTriangle(i, i + 2, i + 3);
    }

    private static Vector2 Dir(float deg) => new Vector2(Mathf.Sin(deg * Mathf.Deg2Rad), Mathf.Cos(deg * Mathf.Deg2Rad));

    private Vector2 P(Vector2 world) => (world - Center) * (rectTransform.rect.width * 0.5f / Half);

    /// Линия окружности с мягкими краями, толщина в точках экрана
    private void Circle(VertexHelper vh, Vector2 at, float r, float width, Color c)
    {
        float m = Half / (rectTransform.rect.width * 0.5f), w = width * 0.5f * m, soft = 1.2f * m;
        Color clear = c;
        clear.a = 0f;
        Ring(vh, at, r - w - soft, r - w, clear, c, 96);
        Ring(vh, at, r - w, r + w, c, c, 96);
        Ring(vh, at, r + w, r + w + soft, c, clear, 96);
    }

    private void Ring(VertexHelper vh, Vector2 at, float r0, float r1, Color c0, Color c1, int n)
    {
        r0 = Mathf.Max(0f, r0);
        int s = vh.currentVertCount;
        for (int i = 0; i <= n; i++)
        {
            Vector2 d = Dir(360f * i / n);
            Vert(vh, P(at + d * r0), c0);
            Vert(vh, P(at + d * r1), c1);
        }
        for (int i = 0; i < n; i++)
        {
            int k = s + i * 2;
            vh.AddTriangle(k, k + 1, k + 3);
            vh.AddTriangle(k, k + 3, k + 2);
        }
    }

    private static void Line(VertexHelper vh, Vector2 a, Vector2 b, float width, Color c)
    {
        Vector2 d = b - a;
        if (d.sqrMagnitude < 1f) return;
        Vector2 side = new Vector2(-d.y, d.x).normalized * width * 0.5f;
        int i = vh.currentVertCount;
        Vert(vh, a - side, c);
        Vert(vh, a + side, c);
        Vert(vh, b + side, c);
        Vert(vh, b - side, c);
        vh.AddTriangle(i, i + 1, i + 2);
        vh.AddTriangle(i, i + 2, i + 3);
    }

    private static void Vert(VertexHelper vh, Vector2 p, Color c) => vh.AddVert(p, c, Vector2.zero);
}
