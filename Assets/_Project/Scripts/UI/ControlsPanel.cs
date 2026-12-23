using System.Collections.Generic;
using TMPro;
using UnityEngine;
using UnityEngine.EventSystems;
using UnityEngine.UI;

/// Экран «Управление»: подключение геймпада по Bluetooth, назначение кнопок, скорость обзора.
/// Строка подсвечивается, когда её кнопка нажата: сразу видно, что геймпад работает.
public class ControlsPanel : MonoBehaviour
{
    private const float ListenTime = 8f;

    private static readonly Color RowColor = new Color(0.05f, 0.08f, 0.13f, 0.86f);
    private static readonly Color HotColor = new Color(0.10f, 0.52f, 0.70f, 0.95f);
    private static readonly Color ListenColor = new Color(0.86f, 0.16f, 0.56f, 0.95f);
    private static readonly Color Cyan = new Color(0.36f, 0.84f, 1f, 1f);

    private class Row { public PadAction Action; public Button Button; public Image Back; public TMP_Text Value; }

    private readonly List<Row> rows = new List<Row>();
    private readonly float[] restAxes = new float[PadInput.Axes + 1];
    private TMP_Text status, speedText, invertText;
    private Row listening;
    private float listenUntil;
    private bool armed;              // все кнопки отпущены, можно слушать новую
    private float nextName;
    private GameObject opener;

    public bool IsOpen => gameObject.activeSelf;

    public static ControlsPanel Create(Transform canvas)
    {
        RectTransform root = Rect(canvas, "Управление: окно", Vector2.zero, Vector2.zero);
        root.anchorMin = Vector2.zero;
        root.anchorMax = Vector2.one;
        root.offsetMin = root.offsetMax = Vector2.zero;
        root.gameObject.AddComponent<Image>().color = new Color(0.01f, 0.02f, 0.04f, 0.88f);
        ControlsPanel p = root.gameObject.AddComponent<ControlsPanel>();
        p.Build(root);
        root.gameObject.SetActive(false);
        return p;
    }

    public void Open(GameObject from)
    {
        opener = from;
        gameObject.SetActive(true);
        transform.SetAsLastSibling();
        Refresh();
        if (PadInput.Active) PadInput.Focus(rows[0].Button.gameObject);
    }

    public void Close()
    {
        listening = null;
        GameSettings.Save();
        gameObject.SetActive(false);
        if (PadInput.Active && opener != null) PadInput.Focus(opener);
    }

    // ---- Построение ----

    private void Build(RectTransform root)
    {
        TMP_Text title = Text(root, "УПРАВЛЕНИЕ", new Vector2(-560f, 425f), new Vector2(620f, 70f), 54f, TextAlignmentOptions.Left);
        title.fontStyle = FontStyles.Bold;
        status = Text(root, "", new Vector2(330f, 418f), new Vector2(1080f, 96f), 27f, TextAlignmentOptions.Left);

        const int perColumn = 7;
        for (int i = 0; i < PadInput.All.Length; i++)
        {
            int c = i / perColumn, r = i % perColumn;
            rows.Add(MakeRow(root, PadInput.All[i], new Vector2(-590f + c * 590f, 310f - r * 84f)));
        }

        Button slower = MakeButton(root, "−", new Vector2(-832f, -318f), new Vector2(90f, 72f), () => AddSpeed(-0.1f));
        speedText = Text(root, "", new Vector2(-590f, -318f), new Vector2(370f, 72f), 28f, TextAlignmentOptions.Center);
        MakeButton(root, "+", new Vector2(-348f, -318f), new Vector2(90f, 72f), () => AddSpeed(0.1f));
        Button invert = MakeButton(root, "", new Vector2(0f, -318f), new Vector2(560f, 72f), () => { PadInput.InvertY = !PadInput.InvertY; Refresh(); });
        invertText = invert.GetComponentInChildren<TMP_Text>();
        MakeButton(root, "Сбросить всё", new Vector2(590f, -318f), new Vector2(560f, 72f), () => { PadInput.ResetAll(); Refresh(); });
        Button back = MakeButton(root, "НАЗАД", new Vector2(0f, -415f), new Vector2(560f, 80f), Close);
        back.GetComponent<Image>().color = new Color(0.80f, 0.17f, 0.58f, 0.95f);
        slower.name = "Медленнее";
    }

    private Row MakeRow(RectTransform root, PadAction action, Vector2 pos)
    {
        var row = new Row { Action = action };
        row.Button = MakeButton(root, "", pos, new Vector2(560f, 74f), () => Listen(row));
        row.Button.name = PadInput.Title(action);
        row.Back = row.Button.GetComponent<Image>();
        TMP_Text name = row.Button.GetComponentInChildren<TMP_Text>();
        name.text = PadInput.Title(action);
        name.alignment = TextAlignmentOptions.Left;
        name.fontSize = 26f;
        name.rectTransform.offsetMin = new Vector2(22f, 0f);
        row.Value = Text(row.Button.transform, "", new Vector2(130f, 0f), new Vector2(270f, 74f), 26f, TextAlignmentOptions.Right);
        row.Value.color = Cyan;
        return row;
    }

    private void AddSpeed(float d)
    {
        PadInput.Speed = Mathf.Round((PadInput.Speed + d) * 10f) / 10f;
        Refresh();
    }

    private void Refresh()
    {
        foreach (Row r in rows) r.Value.text = PadInput.Name(PadInput.Get(r.Action)[0]);
        speedText.text = "Скорость обзора: " + Mathf.RoundToInt(PadInput.Speed * 100f) + "%";
        invertText.text = "Инверсия вверх/вниз: " + (PadInput.InvertY ? "да" : "нет");
    }

    // ---- Назначение ----

    private void Listen(Row row)
    {
        if (listening != null) return;
        listening = row;
        listenUntil = Time.unscaledTime + ListenTime;
        armed = false;
        row.Value.text = "Нажмите…";
        PadInput.Focus(null);           // «Крестик» сейчас назначается, а не нажимает кнопку меню
    }

    private void Update()
    {
        PadInput.Poll();
        if (Time.unscaledTime > nextName)
        {
            nextName = Time.unscaledTime + 0.7f;
            string n = PadInput.DeviceName();
            status.text = n.Length > 0
                ? "Подключён: <color=#5cd6ff>" + n + "</color>\n<size=88%>Нажмите на строку, затем нужную кнопку геймпада.</size>"
                : "Геймпад не подключён. Зажмите <b>SHARE + PS</b> (на PS5 — <b>CREATE + PS</b>), пока не замигает свет,\n<size=88%>затем выберите Wireless Controller в настройках Bluetooth телефона.</size>";
        }

        if (listening != null)
        {
            Capture();
        }
        else if (PadInput.Active && EventSystem.current != null && EventSystem.current.currentSelectedGameObject == null)
        {
            PadInput.Focus(rows[0].Button.gameObject);
        }

        GameObject selected = PadInput.Active && EventSystem.current != null ? EventSystem.current.currentSelectedGameObject : null;
        foreach (Row r in rows)
        {
            Color c = r == listening ? ListenColor : PadInput.Held(r.Action) ? HotColor : RowColor;
            if (r.Button.gameObject == selected && r != listening) c = Color.Lerp(c, Cyan, 0.28f);
            r.Back.color = Color.Lerp(r.Back.color, c, 1f - Mathf.Exp(-18f * Time.unscaledDeltaTime));
        }
    }

    private void Capture()
    {
        if (!armed)
        {
            // Ждём, пока отпустят всё, и запоминаем покой осей: у курков он бывает -1
            for (int i = 0; i < PadInput.Buttons; i++)
                if (PadInput.ReadButton(i)) return;
            for (int i = 1; i <= PadInput.Axes; i++) restAxes[i] = PadInput.ReadAxis(i);
            armed = true;
            return;
        }

        PadBinding found = default;
        bool ok = false;
        // Курок может прийти и осью, и кнопкой сразу: кнопка надёжнее, её проверяем первой
        for (int i = 0; i < PadInput.Buttons && !ok; i++)
        {
            if (!PadInput.ReadButton(i)) continue;
            found = PadBinding.Button(i);
            ok = true;
        }
        for (int i = 1; i <= PadInput.Axes && !ok; i++)
        {
            float v = PadInput.ReadAxis(i), d = v - restAxes[i];
            if (Mathf.Abs(d) < 0.6f || Mathf.Abs(v) < 0.55f) continue;
            found = PadBinding.Stick(i, d > 0f ? 1 : -1);
            ok = true;
        }

        if (!ok && Time.unscaledTime < listenUntil) return;
        if (ok) PadInput.Set(listening.Action, found);
        GameObject row = listening.Button.gameObject;
        listening = null;
        Refresh();
        if (ok) StartCoroutine(Refocus(row));
    }

    /// Возвращает выделение, когда кнопку отпустят: иначе строка сразу нажмётся ещё раз
    private System.Collections.IEnumerator Refocus(GameObject row)
    {
        float until = Time.unscaledTime + 1f;
        while (Time.unscaledTime < until)
        {
            bool held = false;
            for (int i = 0; i < PadInput.Buttons; i++) held |= PadInput.ReadButton(i);
            if (!held) break;
            yield return null;
        }
        yield return null;
        if (PadInput.Active && listening == null) PadInput.Focus(row);
    }

    // ---- Помощники ----

    internal static RectTransform Rect(Transform parent, string name, Vector2 pos, Vector2 size)
    {
        var go = new GameObject(name, typeof(RectTransform));
        var r = (RectTransform)go.transform;
        r.SetParent(parent, false);
        r.anchorMin = r.anchorMax = new Vector2(0.5f, 0.5f);
        r.sizeDelta = size;
        r.anchoredPosition = pos;
        return r;
    }

    internal static TMP_Text Text(Transform parent, string text, Vector2 pos, Vector2 size, float font, TextAlignmentOptions align)
    {
        TextMeshProUGUI t = Rect(parent, "Текст", pos, size).gameObject.AddComponent<TextMeshProUGUI>();
        t.text = text;
        t.fontSize = font;
        t.alignment = align;
        t.color = Color.white;
        t.raycastTarget = false;
        return t;
    }

    internal static Button MakeButton(Transform parent, string label, Vector2 pos, Vector2 size, UnityEngine.Events.UnityAction action)
    {
        RectTransform r = Rect(parent, label, pos, size);
        Image image = r.gameObject.AddComponent<Image>();
        image.color = RowColor;
        Button b = r.gameObject.AddComponent<Button>();
        b.targetGraphic = image;
        b.onClick.AddListener(action);
        TMP_Text t = Text(r, label, Vector2.zero, size, 30f, TextAlignmentOptions.Center);
        t.rectTransform.anchorMin = Vector2.zero;
        t.rectTransform.anchorMax = Vector2.one;
        t.rectTransform.offsetMin = t.rectTransform.offsetMax = Vector2.zero;
        return b;
    }
}
