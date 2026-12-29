using System.Collections.Generic;
using TMPro;
using UnityEngine;
using UnityEngine.UI;

/// Боевой интерфейс: живой прицел, отметки попаданий, список событий, направление урона,
/// полосы здоровья и брони, джойстик, оптика, киношные полосы и заголовки. Строится кодом поверх HUD.
public class CombatHud : MonoBehaviour
{
    private static CombatHud instance;

    private MatchManager match;
    private RectTransform root;
    private CanvasGroup controls;
    private readonly RectTransform[] cross = new RectTransform[4];
    private readonly Image[] crossImg = new Image[4];
    private Image dot;
    private readonly Image[] hitLines = new Image[4];
    private float hitT;
    private Color hitColor;
    private float spread;
    private RectTransform stickBase, stickKnob;
    private Image hpFill, vestFill, hpBack;
    private TMP_Text compass, titleText, subText;
    private RectTransform barTop, barBottom;
    private float bars, barsTarget;
    private float titleA, titleTarget;
    private GameObject scope;
    private readonly List<FeedLine> feed = new List<FeedLine>();
    private readonly List<DamageMark> marks = new List<DamageMark>();
    private float heartNext;

    private class FeedLine { public TMP_Text Text; public float Until; }
    private class DamageMark { public RectTransform Pivot; public Image Img; public Vector3 From; public float Until; }

    public static CombatHud Create(Canvas canvas, MatchManager match)
    {
        CombatHud h = canvas.gameObject.AddComponent<CombatHud>();
        instance = h;
        h.match = match;
        h.Build(canvas);
        return h;
    }

    public static void Letterbox(bool on)
    {
        if (instance != null) instance.barsTarget = on ? 1f : 0f;
    }

    public static void Title(string title, string sub)
    {
        if (instance == null) return;
        bool show = title.Length > 0;
        instance.titleTarget = show ? 1f : 0f;
        if (!show) return;
        instance.titleText.text = title;
        instance.subText.text = sub;
    }

    public static void SetScope(bool on)
    {
        if (instance != null && instance.scope != null && instance.scope.activeSelf != on) instance.scope.SetActive(on);
    }

    // ---- Построение ----

    private void Build(Canvas canvas)
    {
        var go = new GameObject("Бой", typeof(RectTransform));
        root = (RectTransform)go.transform;
        root.SetParent(canvas.transform, false);
        Stretch(root);
        root.SetAsFirstSibling();      // под кнопками и окнами

        BuildScope();
        Sprite round = ArtLib.Icon("round");
        stickBase = Rect(root, "Джойстик", Vector2.zero, new Vector2(260f, 260f), new Vector2(280f, 290f));
        Img(stickBase, round, new Color(1f, 1f, 1f, 0.22f));
        stickKnob = Rect(stickBase, "Ручка", new Vector2(0.5f, 0.5f), new Vector2(110f, 110f), Vector2.zero);
        Img(stickKnob, round, new Color(1f, 1f, 1f, 0.55f));

        for (int i = 0; i < 4; i++)
        {
            bool vert = i < 2;
            cross[i] = Rect(root, "Прицел", new Vector2(0.5f, 0.5f), vert ? new Vector2(3f, 16f) : new Vector2(16f, 3f), Vector2.zero);
            crossImg[i] = Img(cross[i], null, Color.white);
            RectTransform h = Rect(root, "Попадание", new Vector2(0.5f, 0.5f), new Vector2(4f, 24f), Vector2.zero);
            h.localRotation = Quaternion.Euler(0f, 0f, 45f + 90f * i);
            h.anchoredPosition = h.localRotation * new Vector3(0f, 26f, 0f);
            hitLines[i] = Img(h, null, Color.clear);
        }
        dot = Img(Rect(root, "Точка", new Vector2(0.5f, 0.5f), new Vector2(4f, 4f), Vector2.zero), null, Color.white);

        // Здоровье и броня: слева внизу по центру
        hpBack = Img(Rect(root, "Здоровье: фон", new Vector2(0.5f, 0f), new Vector2(430f, 20f), new Vector2(0f, 62f)), null, new Color(0f, 0f, 0f, 0.5f));
        hpFill = Bar(hpBack.rectTransform, new Color(0.92f, 0.95f, 0.92f, 0.95f));
        Image vb = Img(Rect(root, "Броня: фон", new Vector2(0.5f, 0f), new Vector2(430f, 8f), new Vector2(0f, 82f)), null, new Color(0f, 0f, 0f, 0.45f));
        vestFill = Bar(vb.rectTransform, new Color(0.42f, 0.72f, 1f, 0.95f));

        for (int i = 0; i < slots.Length; i++) slots[i] = BuildSlot(i);
        pendingMap = canvas.transform;

        compass = Text(root, "Компас", new Vector2(0.5f, 1f), new Vector2(900f, 44f), new Vector2(0f, -86f), 26f, TextAlignmentOptions.Center);
        compass.color = new Color(1f, 1f, 1f, 0.75f);

        barTop = Rect(canvas.transform, "Полоса сверху", new Vector2(0.5f, 1f), Vector2.zero, Vector2.zero);
        barBottom = Rect(canvas.transform, "Полоса снизу", new Vector2(0.5f, 0f), Vector2.zero, Vector2.zero);
        foreach (RectTransform b in new[] { barTop, barBottom })
        {
            Img(b, null, Color.black);
            b.anchorMin = new Vector2(0f, b.anchorMin.y);
            b.anchorMax = new Vector2(1f, b.anchorMax.y);
            b.pivot = new Vector2(0.5f, b.anchorMin.y);
        }
        titleText = Text(canvas.transform, "Заголовок", new Vector2(0.5f, 0.5f), new Vector2(1700f, 170f), new Vector2(0f, 40f), 128f, TextAlignmentOptions.Center);
        titleText.fontStyle = FontStyles.Bold;
        titleText.characterSpacing = 14f;
        subText = Text(canvas.transform, "Подзаголовок", new Vector2(0.5f, 0.5f), new Vector2(1400f, 70f), new Vector2(0f, -66f), 42f, TextAlignmentOptions.Center);
        subText.characterSpacing = 8f;
        titleText.alpha = subText.alpha = 0f;

        Health.AnyDamage += OnDamage;
        Health.AnyDeath += OnDeath;
    }

    private void OnDestroy()
    {
        Health.AnyDamage -= OnDamage;
        Health.AnyDeath -= OnDeath;
        if (instance == this) instance = null;
    }

    /// Все кнопки скрываются на время заставки
    public void SetControls(CanvasGroup g)
    {
        controls = g;
        touchButtons = g != null ? g.GetComponentsInChildren<Button>(true) : new Button[0];
        ShowButtons();
    }

    private Button[] touchButtons = new Button[0];
    private bool padMode;

    /// С геймпадом экранные кнопки и джойстик не нужны: картинка остаётся чистой. Касание экрана возвращает их
    private void UpdatePadMode()
    {
        if (padMode == PadInput.Active) return;
        padMode = PadInput.Active;
        ShowButtons();
        if (padMode && TouchInput.Instance != null) TouchInput.Instance.OnFireUp();
    }

    private void ShowButtons()
    {
        foreach (Button b in touchButtons) b.gameObject.SetActive(!padMode && (b.name != "fireLeft" || GameSettings.LeftFire));
        stickBase.gameObject.SetActive(!padMode);
    }

    /// Набор кнопок поменяли в настройках
    public static void RefreshButtons()
    {
        if (instance != null) instance.ShowButtons();
    }

    // Счётчик кадров: включается в настройках
    private TMP_Text fps;
    private float fpsTime;
    private int fpsFrames;

    private void UpdateFps()
    {
        if (fps == null) fps = Text(root, "Кадры", new Vector2(0f, 1f), new Vector2(236f, 26f), new Vector2(270f, -276f), 20f, TextAlignmentOptions.Center);
        fps.enabled = GameSettings.ShowFps && !GameSettings.Dev;      // в режиме разработчика кадры уже показаны
        fpsFrames++;
        fpsTime += Time.unscaledDeltaTime;
        if (fpsTime < 0.5f) return;
        if (fps.enabled) fps.text = Mathf.RoundToInt(fpsFrames / fpsTime) + " к/с";
        fpsTime = 0f;
        fpsFrames = 0;
    }

    private void BuildScope()
    {
        const int n = 256;
        var tex = new Texture2D(n, n, TextureFormat.RGBA32, false) { wrapMode = TextureWrapMode.Clamp };
        var px = new Color32[n * n];
        for (int y = 0; y < n; y++)
        {
            for (int x = 0; x < n; x++)
            {
                float r = new Vector2(x - (n - 1) * 0.5f, y - (n - 1) * 0.5f).magnitude / (n * 0.5f);
                px[y * n + x] = new Color(0f, 0f, 0f, Mathf.Clamp01(Mathf.InverseLerp(0.86f, 0.955f, r)));
            }
        }
        tex.SetPixels32(px);
        tex.Apply();
        RectTransform rt = Rect(root, "Оптика", new Vector2(0.5f, 0.5f), new Vector2(1080f, 1080f), Vector2.zero);
        Img(rt, Sprite.Create(tex, new UnityEngine.Rect(0, 0, n, n), new Vector2(0.5f, 0.5f)), Color.white);
        foreach (float s in new[] { -1f, 1f })
            Img(Rect(rt, "Поле", new Vector2(0.5f, 0.5f), new Vector2(1500f, 1100f), new Vector2(s * 1289f, 0f)), null, Color.black);
        Img(Rect(rt, "Линия", new Vector2(0.5f, 0.5f), new Vector2(1030f, 2f), Vector2.zero), null, Color.black);
        Img(Rect(rt, "Линия", new Vector2(0.5f, 0.5f), new Vector2(2f, 1030f), Vector2.zero), null, Color.black);
        foreach (float s in new[] { -1f, 1f })
        {
            Img(Rect(rt, "Линия", new Vector2(0.5f, 0.5f), new Vector2(340f, 8f), new Vector2(s * 345f, 0f)), null, Color.black);
            for (int i = 1; i < 5; i++) Img(Rect(rt, "Метка", new Vector2(0.5f, 0.5f), new Vector2(18f, 2f), new Vector2(0f, s * i * 36f)), null, Color.black);
        }
        Img(Rect(rt, "Линия", new Vector2(0.5f, 0.5f), new Vector2(8f, 340f), new Vector2(0f, -345f)), null, Color.black);
        scope = rt.gameObject;
        scope.SetActive(false);
    }

    // ---- События ----

    private bool IsMe(Health h) => h != null && match != null && match.Player != null && h == match.Player.Health;

    private void OnDamage(Health victim, float amount, BodyPart part, Health attacker)
    {
        if (IsMe(attacker) && !IsMe(victim))
        {
            bool head = part == BodyPart.Head;
            hitT = victim.IsDead ? 0.42f : 0.24f;
            hitColor = victim.IsDead ? new Color(1f, 0.28f, 0.2f) : head ? new Color(1f, 0.82f, 0.3f) : Color.white;
            Sfx.Ui(head ? "headshot" : "hit", head ? 0.55f : 0.5f);
        }
        if (IsMe(victim) && attacker != null) AddMark(attacker.transform.position);
    }

    private void AddMark(Vector3 from)
    {
        foreach (DamageMark m in marks)
        {
            if ((m.From - from).sqrMagnitude > 9f) continue;
            m.Until = Time.time + 1.4f;
            return;
        }
        RectTransform pivot = Rect(root, "Откуда урон", new Vector2(0.5f, 0.5f), Vector2.zero, Vector2.zero);
        Image img = Img(Rect(pivot, "Метка", new Vector2(0.5f, 0.5f), new Vector2(190f, 34f), new Vector2(0f, 250f)), Sprite.Create(ArtLib.Tex("fx_soft"),
            new UnityEngine.Rect(0f, 0f, ArtLib.Tex("fx_soft").width, ArtLib.Tex("fx_soft").height), new Vector2(0.5f, 0.5f)), new Color(1f, 0.18f, 0.1f, 1f));
        marks.Add(new DamageMark { Pivot = pivot, Img = img, From = from, Until = Time.time + 1.4f });
    }

    private void OnDeath(Health dead, bool headshot)
    {
        Health killer = dead.LastAttacker;
        string who = killer != null && killer != dead ? killer.name : "Зона";
        string line = $"{who}  <color=#ff8a5c>{(headshot ? "× в голову" : "×")}</color>  {dead.name}";
        TMP_Text t = Text(root, "Событие", new Vector2(1f, 1f), new Vector2(560f, 38f), Vector2.zero, 26f, TextAlignmentOptions.Right);
        t.text = line;
        if (IsMe(killer)) t.color = new Color(1f, 0.86f, 0.45f);
        feed.Insert(0, new FeedLine { Text = t, Until = Time.time + 6f });
        if (feed.Count > 3) Drop(3);      // ниже уже кнопки
        if (IsMe(killer) && !IsMe(dead)) Announce(headshot ? "Точно в голову" : "Противник уничтожен");
    }

    private TMP_Text announce;
    private float announceUntil;

    private void Announce(string text)
    {
        if (announce == null) announce = Text(root, "Сообщение", new Vector2(0.5f, 0.5f), new Vector2(900f, 60f), new Vector2(0f, -170f), 38f, TextAlignmentOptions.Center);
        announce.text = text;
        announceUntil = Time.time + 1.8f;
    }

    private void Drop(int i)
    {
        Destroy(feed[i].Text.gameObject);
        feed.RemoveAt(i);
    }

    // ---- Кадр ----

    private void LateUpdate()
    {
        float dt = Time.unscaledDeltaTime;
        bars = Mathf.MoveTowards(bars, barsTarget, dt * 1.6f);
        float h = Mathf.SmoothStep(0f, 1f, bars) * 118f;
        barTop.sizeDelta = barBottom.sizeDelta = new Vector2(0f, h);
        titleA = Mathf.MoveTowards(titleA, titleTarget, dt * (titleTarget > 0f ? 0.9f : 2.2f));
        titleText.alpha = titleA;
        subText.alpha = Mathf.Clamp01(titleA * 2f - 1f);
        titleText.characterSpacing = 14f + titleA * 6f;

        bool cinema = barsTarget > 0f;
        if (controls != null)
        {
            controls.alpha = Mathf.MoveTowards(controls.alpha, cinema ? 0f : 1f, dt * 4f);
            controls.blocksRaycasts = !cinema;
        }
        root.gameObject.SetActive(!cinema);
        if (cinema || match == null || match.Player == null) return;

        ThirdPersonController p = match.Player;
        if (pendingMap != null)
        {
            MapHud.Create(root, pendingMap, match);     // остров к этому времени построен
            DevPanel.Create(root, pendingMap, match);
            pendingMap = null;
        }
        UpdateCross(p, dt);
        UpdateBars(p.Health, dt);
        UpdateSlots(p);
        UpdatePadMode();
        UpdateFps();
        UpdateStick();
        UpdateCompass(p.transform);

        for (int i = feed.Count - 1; i >= 0; i--)
        {
            if (Time.time > feed[i].Until) { Drop(i); continue; }
            feed[i].Text.rectTransform.anchoredPosition = new Vector2(-300f, -210f - i * 38f);
            feed[i].Text.alpha = Mathf.Clamp01(feed[i].Until - Time.time);
        }
        for (int i = marks.Count - 1; i >= 0; i--)
        {
            DamageMark m = marks[i];
            float left = m.Until - Time.time;
            if (left <= 0f) { Destroy(m.Pivot.gameObject); marks.RemoveAt(i); continue; }
            Vector3 d = p.transform.InverseTransformPoint(m.From);
            m.Pivot.localRotation = Quaternion.Euler(0f, 0f, -Mathf.Atan2(d.x, d.z) * Mathf.Rad2Deg);
            Color c = m.Img.color;
            c.a = Mathf.Clamp01(left);
            m.Img.color = c;
        }
        if (announce != null) announce.alpha = Mathf.Clamp01((announceUntil - Time.time) * 2f);
    }

    private void UpdateCross(ThirdPersonController p, float dt)
    {
        Weapon w = p.GetComponent<Weapon>();
        ThirdPersonCamera cam = Camera.main != null ? Camera.main.GetComponent<ThirdPersonCamera>() : null;
        bool ads = p.IsAiming && cam != null && cam.FirstPerson;
        bool show = !ads && p.IsAlive && w != null && w.Item != null;
        float moving = TouchInput.Instance != null ? TouchInput.Instance.Move.magnitude : 0f;
        float want = 9f + (w != null && w.Stats != null ? w.Stats.Spread * 7f : 0f) + moving * 12f + (p.IsGrounded ? 0f : 22f) + (w != null && w.ShotCount != lastShots ? 16f : 0f);
        if (w != null) lastShots = w.ShotCount;
        if (p.IsCrouching) want *= 0.7f;
        spread = Mathf.Lerp(spread, want, 1f - Mathf.Exp(-(want > spread ? 30f : 9f) * dt));
        Color c = new Color(1f, 1f, 1f, show ? 0.9f : 0f);
        cross[0].anchoredPosition = new Vector2(0f, spread + 8f);
        cross[1].anchoredPosition = new Vector2(0f, -spread - 8f);
        cross[2].anchoredPosition = new Vector2(spread + 8f, 0f);
        cross[3].anchoredPosition = new Vector2(-spread - 8f, 0f);
        foreach (Image i in crossImg) i.color = c;
        dot.color = c;

        hitT = Mathf.Max(0f, hitT - dt);
        Color hc = hitColor;
        hc.a = Mathf.Clamp01(hitT * 6f);
        foreach (Image i in hitLines) i.color = hc;
    }

    private int lastShots;

    private void UpdateBars(Health h, float dt)
    {
        float k = Mathf.Clamp01(h.CurrentHealth / h.MaxHealth);
        Fill(hpFill, Mathf.MoveTowards(hpFill.rectTransform.anchorMax.x, k, dt * 1.5f));
        hpFill.color = k < 0.3f ? new Color(1f, 0.25f, 0.18f, 0.95f) : new Color(0.92f, 0.95f, 0.92f, 0.95f);
        Fill(vestFill, Mathf.Clamp01((h.CurrentVest + h.CurrentHelmet) / 150f));
        if (h.IsDead || k > 0.3f || Time.time < heartNext) return;
        heartNext = Time.time + 0.95f;
        Sfx.Ui("heart", 0.8f);
    }

    // ---- Оружие в руках и за спиной ----

    private class Slot { public Image Back, Line; public TMP_Text Label; public string Shown; }
    private readonly Slot[] slots = new Slot[Inventory.WeaponSlots];
    private Inventory inventory;
    private float slotFlash;
    private int slotActive;

    /// Плашка оружия: видно, что в руках; касание берёт это оружие
    private Slot BuildSlot(int index)
    {
        RectTransform r = Rect(root, "Оружие " + (index + 1), new Vector2(0.5f, 0f), new Vector2(258f, 60f), new Vector2(index == 0 ? -134f : 134f, 176f));
        var s = new Slot { Back = Img(r, null, new Color(0f, 0f, 0f, 0.5f)) };
        s.Back.raycastTarget = true;
        s.Line = Img(Rect(r, "Черта", new Vector2(0.5f, 0f), new Vector2(258f, 5f), new Vector2(0f, 2.5f)), null, Color.clear);
        s.Label = Text(r, "Название", new Vector2(0.5f, 0.5f), new Vector2(246f, 54f), new Vector2(0f, 2f), 22f, TextAlignmentOptions.Center);
        Button pick = r.gameObject.AddComponent<Button>();
        pick.onClick.AddListener(() => { if (inventory != null) inventory.SelectWeapon(index); });
        MapHud.TouchOnly(pick);
        return s;
    }

    private void UpdateSlots(ThirdPersonController p)
    {
        if (inventory == null)
        {
            inventory = p.GetComponent<Inventory>();
            inventory.Picked += OnPicked;
            slotActive = inventory.ActiveSlot;
        }
        if (slotActive != inventory.ActiveSlot) { slotActive = inventory.ActiveSlot; slotFlash = 1f; }
        slotFlash = Mathf.MoveTowards(slotFlash, 0f, Time.unscaledDeltaTime * 2.5f);
        for (int i = 0; i < slots.Length; i++)
        {
            Slot s = slots[i];
            ItemInstance w = inventory.Weapons[i];
            bool on = i == slotActive && w != null;
            string text = w == null ? "пусто" : w.Def.Name + "  <color=#ffcf70>" + w.Mag + "</color>";
            if (s.Shown != text) s.Label.text = s.Shown = text;
            s.Label.alpha = on ? 1f : w != null ? 0.7f : 0.35f;
            s.Back.color = on ? Color.Lerp(new Color(0.10f, 0.12f, 0.15f, 0.8f), new Color(0.95f, 0.55f, 0.15f, 0.85f), slotFlash) : new Color(0f, 0f, 0f, 0.38f);
            s.Line.color = on ? w.Grade == Rarity.Common ? new Color(1f, 0.62f, 0.2f) : w.GradeColor : Color.clear;
        }
    }

    private void OnPicked(string text)
    {
        Announce(text);
        Sfx.Ui("draw", 0.35f);
    }

    private Transform pendingMap;

    private void UpdateStick()
    {
        TouchInput t = TouchInput.Instance;
        if (t == null) return;
        float scale = root.lossyScale.x > 0f ? 1f / root.lossyScale.x : 1f;
        stickBase.anchoredPosition = t.MoveActive ? (Vector2)t.MoveOrigin * scale : new Vector2(280f, 290f);
        stickKnob.anchoredPosition = t.Move * 90f;
    }

    private void UpdateCompass(Transform p)
    {
        string[] names = { "С", "СВ", "В", "ЮВ", "Ю", "ЮЗ", "З", "СЗ" };
        float yaw = p.eulerAngles.y;
        int i = Mathf.RoundToInt(yaw / 45f) % 8;
        string zone = "";
        SafeZone z = SafeZone.Instance;
        if (z != null && !z.Contains(p.position))
        {
            Vector3 d = p.InverseTransformPoint(new Vector3(z.Center.x, p.position.y, z.Center.z));
            float a = Mathf.Atan2(d.x, d.z) * Mathf.Rad2Deg;
            zone = "   <color=#ff6a4a>ВНЕ ЗОНЫ " + (Mathf.Abs(a) < 25f ? "↑" : a > 0f ? "→" : "←") + " " + Mathf.Max(0, Mathf.RoundToInt(d.magnitude - z.Radius)) + " м</color>";
        }
        compass.text = names[i] + "  " + Mathf.RoundToInt(yaw) + "°" + zone;
    }

    // ---- Помощники ----

    private static void Fill(Image i, float k) => i.rectTransform.anchorMax = new Vector2(k, 1f);

    private static Image Bar(RectTransform back, Color c)
    {
        RectTransform r = Rect(back, "Полоса", Vector2.zero, Vector2.zero, Vector2.zero);
        r.anchorMin = Vector2.zero;
        r.anchorMax = Vector2.one;
        r.offsetMin = r.offsetMax = Vector2.zero;
        return Img(r, null, c);
    }

    private static void Stretch(RectTransform r)
    {
        r.anchorMin = Vector2.zero;
        r.anchorMax = Vector2.one;
        r.offsetMin = r.offsetMax = Vector2.zero;
    }

    internal static RectTransform Rect(Transform parent, string name, Vector2 anchor, Vector2 size, Vector2 pos)
    {
        var go = new GameObject(name, typeof(RectTransform));
        var r = (RectTransform)go.transform;
        r.SetParent(parent, false);
        r.anchorMin = r.anchorMax = anchor;
        r.sizeDelta = size;
        r.anchoredPosition = pos;
        return r;
    }

    internal static Image Img(RectTransform r, Sprite s, Color c)
    {
        Image i = r.gameObject.AddComponent<Image>();
        i.sprite = s;
        i.color = c;
        i.raycastTarget = false;
        return i;
    }

    internal static TMP_Text Text(Transform parent, string name, Vector2 anchor, Vector2 size, Vector2 pos, float font, TextAlignmentOptions align)
    {
        TextMeshProUGUI t = Rect(parent, name, anchor, size, pos).gameObject.AddComponent<TextMeshProUGUI>();
        t.fontSize = font;
        t.alignment = align;
        t.color = Color.white;
        t.raycastTarget = false;
        t.enableWordWrapping = false;
        return t;
    }
}
