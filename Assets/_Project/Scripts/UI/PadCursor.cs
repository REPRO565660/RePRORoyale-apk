using UnityEngine;
using UnityEngine.EventSystems;
using UnityEngine.UI;

/// Рамка вокруг выбранной кнопки, когда игрок пользуется геймпадом. Одна на все экраны игры.
public class PadCursor : MonoBehaviour
{
    private const float Gap = 6f, Line = 4f;

    private readonly RectTransform[] sides = new RectTransform[4];
    private readonly Vector3[] corners = new Vector3[4];
    private Vector2 min, max;
    private bool shown;

    [RuntimeInitializeOnLoadMethod(RuntimeInitializeLoadType.AfterSceneLoad)]
    private static void Boot()
    {
        var go = new GameObject("Рамка геймпада", typeof(Canvas));
        Canvas c = go.GetComponent<Canvas>();
        c.renderMode = RenderMode.ScreenSpaceOverlay;
        c.sortingOrder = 100;
        DontDestroyOnLoad(go);
        go.AddComponent<PadCursor>();
    }

    private void Awake()
    {
        for (int i = 0; i < 4; i++)
        {
            var go = new GameObject("Линия", typeof(RectTransform), typeof(Image));
            go.transform.SetParent(transform, false);
            Image image = go.GetComponent<Image>();
            image.color = new Color(0.36f, 0.84f, 1f, 1f);
            image.raycastTarget = false;
            sides[i] = (RectTransform)go.transform;
            sides[i].anchorMin = sides[i].anchorMax = sides[i].pivot = Vector2.zero;
            go.SetActive(false);
        }
    }

    private void LateUpdate()
    {
        GameObject s = PadInput.Active && EventSystem.current != null ? EventSystem.current.currentSelectedGameObject : null;
        bool on = s != null && s.activeInHierarchy && s.transform is RectTransform;
        if (on != shown)
            foreach (RectTransform r in sides) r.gameObject.SetActive(on);
        if (!on) { shown = false; return; }

        ((RectTransform)s.transform).GetWorldCorners(corners);
        float k = Screen.height / 1080f;
        Vector2 a = (Vector2)corners[0] - Vector2.one * Gap * k, b = (Vector2)corners[2] + Vector2.one * Gap * k;
        float t = shown ? 1f - Mathf.Exp(-26f * Time.unscaledDeltaTime) : 1f;     // рамка перетекает от кнопки к кнопке
        min = Vector2.Lerp(min, a, t);
        max = Vector2.Lerp(max, b, t);
        shown = true;

        float w = Mathf.Max(2f, Line * k);
        Place(0, min.x, min.y, max.x - min.x, w);
        Place(1, min.x, max.y - w, max.x - min.x, w);
        Place(2, min.x, min.y, w, max.y - min.y);
        Place(3, max.x - w, min.y, w, max.y - min.y);
    }

    private void Place(int i, float x, float y, float w, float h)
    {
        sides[i].anchoredPosition = new Vector2(x, y);
        sides[i].sizeDelta = new Vector2(w, h);
    }
}
