using System.Collections.Generic;
using TMPro;
using UnityEngine;
using UnityEngine.EventSystems;
using UnityEngine.UI;

/// Режим разработчика на экране: кнопка DEV с цифрами под мини-картой и окно с помощью и журналом ошибок.
public class DevPanel : MonoBehaviour
{
    private static DevPanel instance;

    private MatchManager match;
    private GameObject corner, window;
    private Button first;
    private TMP_Text stats, about, journal, note;
    private readonly List<System.Action> labels = new List<System.Action>();
    private readonly List<Button> solo = new List<Button>();
    private float time, worst;
    private int frames;
    private string speed = "";

    public static bool IsOpen => instance != null && instance.window != null && instance.window.activeSelf;

    public static void Create(RectTransform battle, Transform canvas, MatchManager match)
    {
        DevPanel p = canvas.gameObject.AddComponent<DevPanel>();
        instance = p;
        p.match = match;
        p.BuildCorner(battle);
        p.BuildWindow(canvas);
    }

    private void OnDestroy()
    {
        if (instance == this) instance = null;
    }

    private void BuildCorner(RectTransform battle)
    {
        RectTransform root = CombatHud.Rect(battle, "Разработчик", new Vector2(0f, 1f), Vector2.zero, Vector2.zero);
        MapHud.Own(root);
        Button dev = ControlsPanel.MakeButton(root, "DEV", new Vector2(80f, -182f), new Vector2(100f, 58f), Open);
        MapHud.TouchOnly(dev);
        dev.GetComponent<Image>().color = new Color(0.80f, 0.17f, 0.58f, 0.80f);
        RectTransform back = ControlsPanel.Rect(root, "Подложка", new Vector2(446f, -328f), new Vector2(400f, 118f));
        CombatHud.Img(back, null, new Color(0.01f, 0.02f, 0.03f, 0.58f)).raycastTarget = false;      // палец проходит сквозь цифры к обзору
        stats = ControlsPanel.Text(back, "", Vector2.zero, new Vector2(380f, 106f), 20f, TextAlignmentOptions.TopLeft);
        corner = root.gameObject;
        corner.SetActive(false);
    }

    private void BuildWindow(Transform canvas)
    {
        RectTransform root = ControlsPanel.Rect(canvas, "Разработчик: окно", Vector2.zero, Vector2.zero);
        root.anchorMin = Vector2.zero;
        root.anchorMax = Vector2.one;
        root.offsetMin = root.offsetMax = Vector2.zero;
        root.gameObject.AddComponent<Image>().color = new Color(0.01f, 0.02f, 0.04f, 0.93f);

        TMP_Text title = ControlsPanel.Text(root, "РЕЖИМ РАЗРАБОТЧИКА", new Vector2(-405f, 430f), new Vector2(780f, 66f), 46f, TextAlignmentOptions.Left);
        title.fontStyle = FontStyles.Bold;
        about = ControlsPanel.Text(root, "", new Vector2(405f, 420f), new Vector2(780f, 90f), 20f, TextAlignmentOptions.Right);

        Toggle(root, 0, "Бессмертие", () => DevMode.God, v => DevMode.God = v);
        Toggle(root, 1, "Бесконечные патроны", () => DevMode.Ammo, v => DevMode.Ammo = v);
        Toggle(root, 2, "Боты не замечают", () => DevMode.Peace, v => DevMode.Peace = v);
        Toggle(root, 3, "Зона стоит", () => DevMode.ZoneFrozen, v => DevMode.ZoneFrozen = v);
        Toggle(root, 4, "Боты на карте", () => DevMode.Reveal, v => DevMode.Reveal = v);

        Do(root, 0, () => "Здоровье и броня", DevMode.Restore);
        Do(root, 1, () => "Взять: " + DevMode.NextWeapon, DevMode.GiveWeapon);
        Do(root, 2, () => "Перенестись: " + DevMode.NextPlace, DevMode.Travel);
        Do(root, 3, () => "Сузить зону сейчас", () => { DevMode.ShrinkZone(); Close(); });
        Do(root, 4, () => "Трое ботов рядом", () => { DevMode.CallBots(); Close(); });
        Do(root, 5, () => "Победить сразу", () => { Close(); DevMode.Win(); });
        note = ControlsPanel.Text(root, "", new Vector2(405f, 98f), new Vector2(780f, 120f), 24f, TextAlignmentOptions.Left);

        RectTransform paper = ControlsPanel.Rect(root, "Журнал", new Vector2(0f, -170f), new Vector2(1590f, 350f));
        paper.gameObject.AddComponent<Image>().color = new Color(0f, 0f, 0f, 0.55f);
        paper.gameObject.AddComponent<RectMask2D>();
        journal = ControlsPanel.Text(paper, "", Vector2.zero, new Vector2(1550f, 326f), 21f, TextAlignmentOptions.TopLeft);
        journal.richText = false;       // в ошибках бывают угловые скобки
        journal.overflowMode = TextOverflowModes.Truncate;

        ControlsPanel.MakeButton(root, "Скопировать журнал", new Vector2(-540f, -405f), new Vector2(510f, 84f), Copy);
        ControlsPanel.MakeButton(root, "Очистить журнал", new Vector2(0f, -405f), new Vector2(510f, 84f), () => { DevMode.ClearLog(); Refresh(); });
        ControlsPanel.MakeButton(root, "ЗАКРЫТЬ", new Vector2(540f, -405f), new Vector2(510f, 84f), Close).GetComponent<Image>().color = new Color(0.80f, 0.17f, 0.58f, 0.95f);
        window = root.gameObject;
        window.SetActive(false);
    }

    private void Toggle(RectTransform root, int row, string title, System.Func<bool> get, System.Action<bool> set)
    {
        Button b = ControlsPanel.MakeButton(root, title, new Vector2(-405f, 340f - row * 71f), new Vector2(780f, 64f), () => { set(!get()); Refresh(); });
        TMP_Text label = b.GetComponentInChildren<TMP_Text>();
        Image back = b.GetComponent<Image>();
        Color off = back.color;
        labels.Add(() =>
        {
            label.text = title + ": " + (get() ? "да" : "нет");
            back.color = get() ? new Color(0.10f, 0.52f, 0.70f, 0.95f) : off;
        });
        solo.Add(b);
        if (first == null) first = b;
    }

    private void Do(RectTransform root, int i, System.Func<string> title, System.Action action)
    {
        var at = new Vector2(i % 2 == 0 ? 207f : 603f, 340f - i / 2 * 71f);
        Button b = ControlsPanel.MakeButton(root, title(), at, new Vector2(384f, 64f), () => { action(); Refresh(); });
        TMP_Text label = b.GetComponentInChildren<TMP_Text>();
        label.enableAutoSizing = true;
        label.fontSizeMin = 18f;
        label.fontSizeMax = 28f;
        labels.Add(() => label.text = title());
        solo.Add(b);
    }

    // ---- Окно ----

    public static void Toggle()
    {
        if (instance == null) return;
        if (IsOpen) instance.Close();
        else instance.Open();
    }

    private void Open()
    {
        if (!DevMode.On || SettingsPanel.AnyOpen || match.Player == null || !match.Player.IsAlive || match.Intro || match.Finished) return;
        if (MapHud.IsOpen) MapHud.Toggle();
        window.SetActive(true);
        window.transform.SetAsLastSibling();
        note.text = NetSession.Active ? "По Wi-Fi помощь выключена:\nработают только цифры и журнал." : "Помощь действует только в одиночной игре.\nМатч на паузе, пока окно открыто.";
        Refresh();
        if (!NetSession.Active) Time.timeScale = 0f;
        if (PadInput.Active) PadInput.Focus(first.gameObject);
    }

    public static void CloseIfOpen()
    {
        if (IsOpen) instance.Close();
    }

    private void Close()
    {
        window.SetActive(false);
        if (!NetSession.Active) Time.timeScale = 1f;
        if (PadInput.Active) PadInput.Focus(null);
    }

    private void Refresh()
    {
        foreach (System.Action a in labels) a();
        foreach (Button b in solo) b.interactable = DevMode.Cheats;
        about.text = "Сборка " + DevMode.Build + "\n" + DevMode.Device;
        journal.text = "Журнал ошибок (" + DevMode.Errors + ")\n" + DevMode.LogText(6);
    }

    private void Copy()
    {
        GUIUtility.systemCopyBuffer = DevMode.Report(State());
        note.text = "Журнал скопирован.\nВставьте его в чат с Claude.";
    }

    // ---- Цифры на экране ----

    private void Update()
    {
        // Окно открыли пальцем, а потом взяли геймпад: крестовине нужна выделенная кнопка
        if (IsOpen && PadInput.Active && EventSystem.current != null && EventSystem.current.currentSelectedGameObject == null)
            PadInput.Focus(first.gameObject);
        bool show = DevMode.On;
        if (corner.activeSelf != show) corner.SetActive(show);
        if (!show) return;
        frames++;
        time += Time.unscaledDeltaTime;
        worst = Mathf.Max(worst, Time.unscaledDeltaTime);
        if (time < 0.5f) return;
        speed = Mathf.RoundToInt(frames / time) + " к/с, худший кадр " + Mathf.RoundToInt(worst * 1000f) + " мс";
        frames = 0;
        time = worst = 0f;
        stats.text = State();
    }

    private string State()
    {
        string s = speed;
        if (match.Player != null)
        {
            Vector3 at = match.Player.transform.position;
            s += "\nx " + at.x.ToString("0") + ", y " + at.y.ToString("0.0") + ", z " + at.z.ToString("0") + ", взгляд " + match.Player.transform.eulerAngles.y.ToString("0");
        }
        s += "\nЖивых " + match.AliveCount + ", ошибок " + DevMode.Errors;
        string help = (DevMode.God ? " бессмертие" : "") + (DevMode.Ammo ? " патроны" : "") + (DevMode.Peace ? " мир" : "") + (DevMode.ZoneFrozen ? " зона" : "");
        if (help.Length > 0) s += "\nВключено:" + help;
        return s;
    }
}
