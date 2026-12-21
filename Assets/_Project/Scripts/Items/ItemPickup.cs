using UnityEngine;

/// Предмет на земле. Id одинаков на хосте и клиентах: по нему лут синхронизируется по Wi-Fi.
public class ItemPickup : MonoBehaviour
{
    public int Id;
    public ItemInstance Item { get; private set; }

    public void Init(ItemInstance item)
    {
        Item = item;
        Refresh();
    }

    public void Refresh()
    {
        name = "Лут: " + Item.Title + (Item.Count > 1 ? " ×" + Item.Count : "");
    }
}
