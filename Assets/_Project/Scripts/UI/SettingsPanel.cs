using System.Collections.Generic;
using TMPro;
using UnityEngine;
using UnityEngine.UI;

/// Экран «Настройки»: звук, обзор, графика. Открывается из главного меню и в бою.
/// В бою это ещё и пауза: одиночный матч останавливается, игра по Wi-Fi идёт дальше.
public class SettingsPanel : MonoBehaviour
{
    private static SettingsPanel current;

    private class Row { public TMP_Text Value; public RectTransform Fill; public System.Func<string> Text; public System.Func<float> Part; }

    private readonly List<Row> rows = new List<Row>();
    private ControlsPanel controls;
    private Button first;
    private GameObject opener;
    private Transform canvas;
    private bool inMatch;

    /// Открыты настройки или назначение кнопок: бой не должен читать нажатия
    public static bool AnyOpen => DevPanel.IsOpen || current != null && (current.gameObject.activeSelf || current.controls != null && current.controls.IsOpen);

    /// quit — выход в меню; задан только в бою
    public static SettingsPanel Create(Transform canvas, System.Action quit)
    {
        RectTransform root = ControlsPanel.Rect(canvas, "Настройки: окно", Vector2.zero, Vector2.zero);
        root.anchorMin = Vector2.zero;
        root.anchorMax = Vector2.one;
        root.offsetMin = root.offsetMax = Vector2.zero;
        root.gameObject.AddComponent<Image>().color = new Color(0.01f, 0.02f, 0.04f, 0.90f);
        SettingsPanel p = root.gameObject.AddComponent<SettingsPanel>();
        p.canvas = canvas;
        p.inMatch = quit != null;
        p.Build(root, quit);
        root.gameObject.SetActive(false);
        current = p;
        return p;
    }

    public bool ControlsOpen => controls != null && controls.IsOpen;

    public bool IsOpen => gameObject.activeSelf || controls != null && controls.IsOpen;

    public void Open(GameObject from)
    {
        opener = from;
        gameObject.SetActive(true);
        transform.SetAsLastSibling();
        Refresh();
        Pause(true);
        if (PadInput.Active) PadInput.Focus(first.gameObject);
    }

    public void Close()
    {
        GameSettings.Save();
        if (controls != null) controls.gameObject.SetActive(false);
        gameObject.SetActive(false);
        Pause(false);
        if (PadInput.Active) PadInput.Focus(inMatch ? null : opener);
    }

    private void Pause(bool on)
    {
        if (inMatch && !NetSession.Active) Time.timeScale = on ? 0f : 1f;
    }

    private void OnDestroy()
    {
        if (current == this) current = null;
    }

    private void Build(RectTransform root, System.Action quit)
    {
        TMP_Text title = ControlsPanel.Text(root, inMatch ? "ПАУЗА И НАСТРОЙКИ" : "НАСТРОЙКИ", new Vector2(-405f, 405f), new Vector2(780f, 70f), 54f, TextAlignmentOptions.Left);
        title.fontStyle = FontStyles.Bold;

        Percent(root, 0, 0, "Музыка", () => GameSettings.Music, v => { GameSettings.Music = v; Sfx.ApplyVolumes(); }, 0f, 1f);
        Percent(root, 0, 1, "Звуки боя", () => GameSettings.Sound, v => { GameSettings.Sound = v; Sfx.ApplyVolumes(); Sfx.Ui("hit", 0.6f); }, 0f, 1f);
        Percent(root, 0, 2, "Скорость обзора", () => GameSettings.Sensitivity, v => GameSettings.Sensitivity = v, 0.3f, 2f);
        Percent(root, 0, 3, "Скорость в прицеле", () => GameSettings.AimSensitivity, v => GameSettings.AimSensitivity = v, 0.3f, 2f);

        int last = GameSettings.QualityNames.Length - 1;
        Add(root, 1, 0, "Качество картинки", () => GameSettings.QualityNames[GameSettings.Quality], () => GameSettings.Quality / (float)last,
            d => { GameSettings.Quality += d; GraphicsTuning.Refresh(); });
        Add(root, 1, 1, "Кадров в секунду", () => GameSettings.Fps.ToString(), () => GameSettings.Fps > 30 ? 1f : 0.5f,
            d => { GameSettings.Fps = d > 0 ? 60 : 30; Application.targetFrameRate = GameSettings.Fps; });
        Switch(root, 1, 2, "Показывать кадры", () => GameSettings.ShowFps, v => GameSettings.ShowFps = v);
        Switch(root, 1, 3, "Второй «Огонь» слева", () => GameSettings.LeftFire, v => { GameSettings.LeftFire = v; CombatHud.RefreshButtons(); });

        ControlsPanel.MakeButton(root, "Кнопки геймпада", new Vector2(-540f, -110f), new Vector2(510f, 78f), OpenControls);
        ControlsPanel.MakeButton(root, "Сбросить настройки", new Vector2(0f, -110f), new Vector2(510f, 78f), () =>
        {
            GameSettings.Reset();
            Sfx.ApplyVolumes();
            GraphicsTuning.Refresh();
            CombatHud.RefreshButtons();
            Application.targetFrameRate = GameSettings.Fps;
            Refresh();
        });
        devLabel = ControlsPanel.MakeButton(root, "Режим разработчика", new Vector2(540f, -110f), new Vector2(510f, 78f), () =>
        {
            GameSettings.Dev = !GameSettings.Dev;
            Refresh();
        }).GetComponentInChildren<TMP_Text>();
        var accent = new Color(0.80f, 0.17f, 0.58f, 0.95f);
        if (inMatch)
        {
            ControlsPanel.MakeButton(root, "ПРОДОЛЖИТЬ", new Vector2(-405f, -290f), new Vector2(780f, 104f), Close).GetComponent<Image>().color = accent;
            ControlsPanel.MakeButton(root, "Выйти в меню", new Vector2(405f, -290f), new Vector2(780f, 104f), () => { Close(); quit(); });
        }
        else
        {
            ControlsPanel.MakeButton(root, "НАЗАД", new Vector2(0f, -290f), new Vector2(560f, 92f), Close).GetComponent<Image>().color = accent;
        }
    }

    private TMP_Text devLabel;

    private void OpenControls()
    {
        if (controls == null) controls = ControlsPanel.Create(canvas);
        controls.Open(first.gameObject);
    }

    private void Percent(RectTransform root, int column, int row, string title, System.Func<float> get, System.Action<float> set, float min, float max) =>
        Add(root, column, row, title, () => Mathf.RoundToInt(get() * 100f) + "%", () => Mathf.InverseLerp(min, max, get()),
            d => set(Mathf.Round((get() + d * 0.1f) * 10f) / 10f));

    private void Switch(RectTransform root, int column, int row, string title, System.Func<bool> get, System.Action<bool> set) =>
        Add(root, column, row, title, () => get() ? "Да" : "Нет", () => get() ? 1f : 0f, _ => set(!get()));

    /// Строка: название, «−», значение с полосой, «+»
    private void Add(RectTransform root, int column, int row, string title, System.Func<string> text, System.Func<float> part, System.Action<int> change)
    {
        var at = new Vector2(column == 0 ? -405f : 405f, 290f - row * 94f);
        RectTransform line = ControlsPanel.Rect(root, title, at, new Vector2(780f, 80f));
        line.gameObject.AddComponent<Image>().color = new Color(0.05f, 0.08f, 0.13f, 0.86f);
        ControlsPanel.Text(line, title, new Vector2(-205f, 0f), new Vector2(340f, 80f), 28f, TextAlignmentOptions.Left);
        var r = new Row { Text = text, Part = part };
        Button less = ControlsPanel.MakeButton(line, "−", new Vector2(8f, 0f), new Vector2(84f, 70f), () => { change(-1); Refresh(); });
        RectTransform bar = ControlsPanel.Rect(line, "Полоса", new Vector2(168f, 0f), new Vector2(216f, 58f));
        bar.gameObject.AddComponent<Image>().color = new Color(0f, 0f, 0f, 0.45f);
        r.Fill = ControlsPanel.Rect(bar, "Значение", Vector2.zero, Vector2.zero);
        r.Fill.anchorMin = Vector2.zero;
        r.Fill.offsetMin = r.Fill.offsetMax = Vector2.zero;
        r.Fill.gameObject.AddComponent<Image>().color = new Color(0.10f, 0.52f, 0.70f, 0.75f);
        r.Value = ControlsPanel.Text(bar, "", Vector2.zero, new Vector2(216f, 58f), 28f, TextAlignmentOptions.Center);
        ControlsPanel.MakeButton(line, "+", new Vector2(328f, 0f), new Vector2(84f, 70f), () => { change(1); Refresh(); });
        rows.Add(r);
        if (first == null) first = less;
    }

    private void Refresh()
    {
        devLabel.text = "Режим разработчика: " + (GameSettings.Dev ? "да" : "нет");
        foreach (Row r in rows)
        {
            r.Value.text = r.Text();
            r.Fill.anchorMax = new Vector2(Mathf.Clamp01(r.Part()), 1f);
        }
    }
}
