using System.Collections;
using UnityEngine;
using UnityEngine.EventSystems;
using UnityEngine.UI;

/// Главный экран: боец в маске под дождём. Картинка объёмная — сдвигается от наклона телефона,
/// неон мерцает, изредка бьёт молния. Кнопки выезжают по очереди.
public class MenuScreen : MonoBehaviour
{
    private const float ImageAspect = 16f / 9f;
    private const float Overscan = 1.05f;       // запас по краям для движения картинки

    [SerializeField] private RawImage art;
    [SerializeField] private RectTransform column;
    [SerializeField] private CanvasGroup black;

    private Material mat;
    private RectTransform area;
    private float time;
    private Vector2 tilt, rest;
    private bool restSet;
    private float flash, nextFlash = 5f;
    private float neon, neonTarget, nextNeon;
    private bool leaving;

    private void Awake()
    {
        area = (RectTransform)transform;
        Shader s = Resources.Load<Shader>("Shaders/ReproMenu");
        if (s != null && s.isSupported && art != null)
        {
            mat = new Material(s);
            mat.SetTexture("_Mask", Resources.Load<Texture2D>("Art/Menu/menu_mask"));
            mat.SetFloat("_Aspect", ImageAspect);
            art.material = mat;
        }
        Application.targetFrameRate = GameSettings.Fps;
        Screen.sleepTimeout = SleepTimeout.SystemSetting;
        Apply(0f);
    }

    private void Start()
    {
        Sfx.Ambient("rain", 0.38f);
        Sfx.Music("music_menu", 0.55f, true, 3f);
    }

    private void Update()
    {
        float dt = Mathf.Min(Time.unscaledDeltaTime, 0.05f);
        time += dt;

        // Наклон телефона относительно того, как его держат
        Vector2 a = new Vector2(Input.acceleration.x, Input.acceleration.y);
        if (!restSet && a != Vector2.zero) { rest = a; restSet = true; }
        rest = Vector2.Lerp(rest, a, dt * 0.25f);
        tilt = Vector2.Lerp(tilt, Vector2.ClampMagnitude((a - rest) * 2.2f, 1f), 1f - Mathf.Exp(-6f * dt));

        // Неон: ровное дыхание и редкие провалы, как у старой вывески
        if (time > nextNeon)
        {
            bool dip = Random.value < 0.22f;
            neonTarget = dip ? -0.65f : Random.Range(0.15f, 0.75f);
            nextNeon = time + (dip ? Random.Range(0.04f, 0.09f) : Random.Range(0.12f, 0.9f));
        }
        neon = Mathf.Lerp(neon, neonTarget, 1f - Mathf.Exp(-22f * dt));

        if (time > nextFlash)
        {
            nextFlash = time + Random.Range(9f, 17f);
            StartCoroutine(Lightning());
        }
        flash = Mathf.Max(0f, flash - dt * 3.2f);
        Apply(time);
        UpdateFocus(dt);
    }

    /// Геймпад в меню: крестовина или стик выбирают кнопку, она выдвигается вперёд, «Крестик» нажимает
    private void UpdateFocus(float dt)
    {
        PadInput.Poll();
        if (buttons == null)
        {
            buttons = column.GetComponentsInChildren<Button>(true);
            menu = GetComponent<MainMenu>();
            group = column.gameObject.AddComponent<CanvasGroup>();
        }
        EventSystem e = EventSystem.current;
        if (e == null || buttons.Length == 0) return;
        bool window = menu != null && menu.HasWindow;
        group.interactable = !window;        // из открытого окна крестовина не уходит на кнопки под ним
        if (PadInput.Active && !window && !leaving)
        {
            GameObject s = e.currentSelectedGameObject;
            if (s == null || !s.activeInHierarchy) PadInput.Focus(buttons[0].gameObject);
        }
        foreach (Button b in buttons)
        {
            bool on = PadInput.Active && !window && e.currentSelectedGameObject == b.gameObject;
            b.transform.localScale = Vector3.Lerp(b.transform.localScale, Vector3.one * (on ? 1.08f : 1f), 1f - Mathf.Exp(-16f * dt));
        }
    }

    private Button[] buttons;
    private MainMenu menu;
    private CanvasGroup group;

    private IEnumerator Lightning()
    {
        flash = 0.7f;
        yield return new WaitForSecondsRealtime(0.11f);
        flash = 1f;
        yield return new WaitForSecondsRealtime(Random.Range(0.5f, 1.1f));
        Sfx.Ui("thunder", 0.7f);
    }

    /// Положение всего экрана в момент t
    public void Apply(float t)
    {
        if (area == null) area = (RectTransform)transform;
        Vector2 size = area.rect.size;
        if (art != null && size.y > 1f)
        {
            // Картинка закрывает экран целиком; на узких экранах прижата вправо, чтобы боец был виден
            float w = Mathf.Max(size.x, size.y * ImageAspect) * Overscan;
            art.rectTransform.sizeDelta = new Vector2(w, w / ImageAspect);
            art.rectTransform.anchoredPosition = new Vector2(-(w - size.x) * 0.5f + (w - size.x) * 0.04f, 0f);
        }
        if (mat != null)
        {
            float settle = 1f - Mathf.Exp(-t * 0.7f);
            var shift = new Vector2(Mathf.Sin(t * 0.37f) * 0.006f + tilt.x * 0.008f, Mathf.Sin(t * 0.29f + 1f) * 0.003f + tilt.y * 0.005f);
            mat.SetVector("_View", new Vector4(shift.x, shift.y, Mathf.Lerp(1.16f, 1.02f, settle) + 0.012f * Mathf.Sin(t * 0.21f), 0f));
            mat.SetFloat("_Neon", neon);
            mat.SetFloat("_Flash", flash * flash);
            mat.SetFloat("_Clock", Mathf.Repeat(t, 600f));
        }
        if (black != null && !leaving)
        {
            black.alpha = 1f - Mathf.SmoothStep(0f, 1f, t / 1.1f);
            black.blocksRaycasts = false;
        }
        if (column == null || t > 3f && settled) return;
        for (int i = 0; i < column.childCount; i++)
        {
            float k = Mathf.SmoothStep(0f, 1f, Mathf.Clamp01((t - 0.55f - i * 0.09f) / 0.5f));
            var item = (RectTransform)column.GetChild(i);
            if (item.TryGetComponent(out CanvasGroup g)) g.alpha = k;
            item.anchoredPosition = new Vector2(Mathf.Lerp(-90f, 0f, k), item.anchoredPosition.y);
        }
        settled = t > 3f;
    }

    private bool settled;

    /// Кадр для проверки в редакторе
    public void Preview(float t)
    {
        Awake();
        neon = 0.5f;
        Apply(t);
    }

    /// Плавно гасит экран и выполняет действие: загрузка матча не выглядит зависанием
    public void Leave(System.Action then)
    {
        if (leaving) return;
        leaving = true;
        StartCoroutine(FadeOut(then));
    }

    private IEnumerator FadeOut(System.Action then)
    {
        Sfx.Ui("draw", 0.6f);
        black.blocksRaycasts = true;
        for (float t = 0f; t < 0.4f; t += Time.unscaledDeltaTime)
        {
            black.alpha = t / 0.4f;
            yield return null;
        }
        black.alpha = 1f;
        yield return null;
        then();
    }

    private void OnDestroy()
    {
        if (mat != null) Destroy(mat);
    }
}
