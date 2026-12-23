using System.Collections.Generic;
using System.Text;
using TMPro;
using UnityEngine;
using UnityEngine.UI;

/// Панель рюкзака: 12 слотов в сетке и строка «надето». Нажатие на слот — лечиться или надеть броню.
/// Слоты создаются кодом внутри grid (у него GridLayoutGroup). Игра на паузу не ставится.
/// Компонент вешается на объект, который всегда активен (например, на Canvas),
/// а поле panel указывает на саму панель, которую он прячет и показывает.
public class InventoryPanel : MonoBehaviour
{
    [SerializeField] private GameObject panel;          // показывается и прячется по кнопке
    [SerializeField] private RectTransform grid;        // контейнер слотов с GridLayoutGroup
    [SerializeField] private TMP_Text equipText;        // жилет, шлем и оружие
    [SerializeField] private float refreshInterval = 0.2f;

    private static readonly Color EmptyColor = new Color(0.15f, 0.15f, 0.18f, 0.9f);

    private readonly List<Image> slotImages = new List<Image>();
    private readonly List<TMP_Text> slotLabels = new List<TMP_Text>();
    private readonly StringBuilder sb = new StringBuilder();
    private Inventory inventory;
    private float nextRefresh;
    private bool open;

    private void Start()
    {
        if (panel == null || grid == null)
        {
            Debug.LogError("InventoryPanel: назначьте panel и grid в инспекторе");
            enabled = false;
            return;
        }
        for (int i = 0; i < Inventory.BackpackSlots; i++) CreateSlot(i);
        panel.SetActive(false);
    }

    public bool IsOpen => open;

    /// Кнопка «Рюкзак» и кнопка «Закрыть» внутри панели
    public void TogglePanel()
    {
        open = !open;
        panel.SetActive(open);
        if (open) Refresh();
        if (PadInput.Active) PadInput.Focus(open && slotImages.Count > 0 ? slotImages[0].gameObject : null);
    }

    private void Update()
    {
        if (!open) return;
        if (inventory == null)
        {
            ThirdPersonController p = MatchManager.Instance != null ? MatchManager.Instance.Player : null;
            if (p == null) return;
            inventory = p.GetComponent<Inventory>();
        }
        if (Time.unscaledTime < nextRefresh) return;
        nextRefresh = Time.unscaledTime + refreshInterval;
        Refresh();
    }

    private void CreateSlot(int index)
    {
        var go = new GameObject("Слот " + (index + 1), typeof(RectTransform), typeof(Image), typeof(Button));
        go.transform.SetParent(grid, false);

        var image = go.GetComponent<Image>();
        image.color = EmptyColor;
        go.GetComponent<Button>().onClick.AddListener(() => Use(index));

        TMP_Text label = new GameObject("Текст", typeof(RectTransform)).AddComponent<TextMeshProUGUI>();
        label.transform.SetParent(go.transform, false);
        label.rectTransform.anchorMin = Vector2.zero;
        label.rectTransform.anchorMax = Vector2.one;
        label.rectTransform.offsetMin = Vector2.zero;
        label.rectTransform.offsetMax = Vector2.zero;
        label.enableAutoSizing = true;      // длинные названия мельче, а не поверх соседей
        label.fontSizeMin = 14f;
        label.fontSizeMax = 22f;
        label.alignment = TextAlignmentOptions.Center;
        label.raycastTarget = false;
        label.text = "";

        slotImages.Add(image);
        slotLabels.Add(label);
    }

    private void Use(int index)
    {
        if (inventory == null) return;
        inventory.UseBackpack(index);
        Refresh();
    }

    private void Refresh()
    {
        if (inventory == null) return;

        for (int i = 0; i < slotLabels.Count; i++)
        {
            if (i < inventory.Backpack.Count)
            {
                ItemInstance it = inventory.Backpack[i];
                slotLabels[i].text = it.Count > 1 ? $"{it.Title}\n×{it.Count}" : it.Title;
                slotImages[i].color = Color.Lerp(EmptyColor, it.Def.Tint, 0.5f);
            }
            else
            {
                slotLabels[i].text = "";
                slotImages[i].color = EmptyColor;
            }
        }

        if (equipText != null) equipText.text = BuildEquipText();
    }

    private string BuildEquipText()
    {
        sb.Clear();
        for (int i = 0; i < inventory.Weapons.Length; i++)
        {
            ItemInstance w = inventory.Weapons[i];
            string mark = i == inventory.ActiveSlot ? "► " : "  ";
            sb.Append(mark).Append("Оружие ").Append(i + 1).Append(": ").Append(w != null ? w.Title : "пусто").Append('\n');
        }
        sb.Append("Жилет: ").Append(inventory.Vest != null ? inventory.Vest.Title : "нет").Append('\n');
        sb.Append("Шлем: ").Append(inventory.Helmet != null ? inventory.Helmet.Title : "нет");
        return sb.ToString();
    }
}
