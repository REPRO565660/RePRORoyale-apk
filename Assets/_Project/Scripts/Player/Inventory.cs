using System.Collections;
using System.Collections.Generic;
using UnityEngine;

/// Инвентарь персонажа: 2 слота оружия, рюкзак на 12 слотов, жилет и шлем.
/// Работает и для игрока, и для ботов. Вещи умершего падают на землю.
public class Inventory : MonoBehaviour
{
    public const int WeaponSlots = 2;
    public const int BackpackSlots = 12;
    public const float AutoPickupRange = 1.5f;

    public ItemInstance[] Weapons { get; } = new ItemInstance[WeaponSlots];
    public List<ItemInstance> Backpack { get; } = new List<ItemInstance>();
    public ItemInstance Vest { get; private set; }
    public ItemInstance Helmet { get; private set; }
    public int ActiveSlot { get; private set; }
    public ItemInstance ActiveWeapon => Weapons[ActiveSlot];
    public bool IsUsing { get; private set; }

    public bool HasFreeWeaponSlot
    {
        get
        {
            foreach (ItemInstance w in Weapons)
                if (w == null) return true;
            return false;
        }
    }

    public event System.Action Changed;

    private Health health;
    public bool Mirror;        // клиент по Wi-Fi: состояние приходит с хоста, сам ничего не решает
    public bool NetReloading;  // клиент по Wi-Fi: идёт ли перезарядка на хосте

    private void Awake()
    {
        health = GetComponent<Health>();
        health.Died += _ => DropEverything();
    }

    private void Update()
    {
        if (Mirror || health.IsDead) return;
        ItemPickup ammo = LootManager.Instance != null ? LootManager.Instance.NearestAmmo(transform.position, AutoPickupRange) : null;
        if (ammo != null) TryPick(ammo);
    }

    /// Стартовый набор: пистолет в руках и патроны в рюкзаке
    public void GiveStartingLoadout()
    {
        Weapons[0] = new ItemInstance(ItemCatalog.Pistol, Rarity.Common);
        ActiveSlot = 0;
        AddStackable(new ItemInstance(ItemCatalog.AmmoPistol, Rarity.Common, 36));
        Changed?.Invoke();
    }

    /// Берёт предмет целиком, если хватило места. Частично — уменьшает Count и возвращает false.
    public bool Add(ItemInstance item)
    {
        bool full;
        if (item.IsWeapon)
        {
            AddWeapon(item);
            full = true;
        }
        else if (item.IsArmor)
        {
            full = AddArmor(item);
        }
        else
        {
            full = AddStackable(item);
        }
        Changed?.Invoke();
        return full;
    }

    /// Подбор лежащего предмета. Если места нет, предмет остаётся на земле.
    public bool TryPick(ItemPickup pickup)
    {
        if (Mirror || pickup == null) return false;
        if (Add(pickup.Item))
        {
            if (LootManager.Instance != null) LootManager.Instance.Remove(pickup);
            return true;
        }
        pickup.Refresh();
        LootManager.Instance?.NotifyUpdated(pickup);
        return false;
    }

    /// Кнопка «подобрать»: ближайший предмет в радиусе (для игрока без фильтра, оружие заменяет текущее)
    public bool PickupNearest(float range)
    {
        ItemPickup p = LootManager.Instance != null ? LootManager.Instance.Nearest(transform.position, range) : null;
        if (Mirror)
        {
            if (p != null) NetRoot.SendCmd("pickup", p.Id);
            return false;
        }
        return p != null && TryPick(p);
    }

    /// Патроны и медикаменты складываются в стопки
    private bool AddStackable(ItemInstance item)
    {
        int left = item.Count;
        foreach (ItemInstance slot in Backpack)
        {
            if (left <= 0) break;
            if (slot.Def != item.Def || slot.Count >= slot.Def.MaxStack) continue;
            int add = Mathf.Min(left, slot.Def.MaxStack - slot.Count);
            slot.Count += add;
            left -= add;
        }
        while (left > 0 && Backpack.Count < BackpackSlots)
        {
            int add = Mathf.Min(left, item.Def.MaxStack);
            Backpack.Add(new ItemInstance(item.Def, item.Grade, add));
            left -= add;
        }
        item.Count = left;
        return left <= 0;
    }

    /// Пустой слот — сюда; оба заняты — заменяем текущий, старое оружие падает рядом
    private void AddWeapon(ItemInstance item)
    {
        for (int i = 0; i < Weapons.Length; i++)
        {
            if (Weapons[i] != null) continue;
            Weapons[i] = item;
            ActiveSlot = i;
            return;
        }
        if (LootManager.Instance != null) LootManager.Instance.Drop(Weapons[ActiveSlot], transform.position);
        Weapons[ActiveSlot] = item;
    }

    /// Лучший жилет или шлем надевается сразу; худший идёт в рюкзак
    private bool AddArmor(ItemInstance item)
    {
        bool isVest = item.Kind == ItemKind.Vest;
        ItemInstance current = isVest ? Vest : Helmet;
        if (current != null && item.ArmorValue <= current.ArmorValue)
            return AddBackpackItem(item);

        EquipArmor(item);
        if (current != null && !AddBackpackItem(current) && LootManager.Instance != null)
            LootManager.Instance.Drop(current, transform.position);
        return true;
    }

    private void EquipArmor(ItemInstance item)
    {
        if (item.Kind == ItemKind.Vest)
        {
            Vest = item;
            health.EquipVest(item.ArmorValue);
        }
        else
        {
            Helmet = item;
            health.EquipHelmet(item.ArmorValue);
        }
    }

    private bool AddBackpackItem(ItemInstance item)
    {
        if (Backpack.Count >= BackpackSlots) return false;
        Backpack.Add(item);
        return true;
    }

    /// Нажатие на слот рюкзака: лечиться (медикаменты со временем) или надеть броню
    public void UseBackpack(int index)
    {
        if (Mirror) { NetRoot.SendCmd("use", index); return; }
        if (IsUsing || health.IsDead || index < 0 || index >= Backpack.Count) return;
        ItemInstance item = Backpack[index];
        if (item.IsHeal) StartCoroutine(UseRoutine(item));
        else if (item.IsArmor) EquipFromBackpack(item);
    }

    /// Для ботов: первый медикамент из рюкзака. Возвращает true, если лечение началось.
    public bool UseFirstHeal()
    {
        if (IsUsing) return false;
        foreach (ItemInstance item in Backpack)
        {
            if (!item.IsHeal) continue;
            UseBackpack(Backpack.IndexOf(item));
            return true;
        }
        return false;
    }

    private IEnumerator UseRoutine(ItemInstance item)
    {
        IsUsing = true;
        Changed?.Invoke();
        yield return new WaitForSeconds(item.Def.UseTime);
        IsUsing = false;

        if (!health.IsDead && Backpack.Contains(item))
        {
            health.Heal(item.Def.Value);
            item.Count--;
            if (item.Count <= 0) Backpack.Remove(item);
        }
        Changed?.Invoke();
    }

    private void EquipFromBackpack(ItemInstance item)
    {
        bool isVest = item.Kind == ItemKind.Vest;
        ItemInstance old = isVest ? Vest : Helmet;
        Backpack.Remove(item);
        EquipArmor(item);
        if (old != null) Backpack.Add(old);
        Changed?.Invoke();
    }

    public void SwitchWeapon()
    {
        if (Mirror) { NetRoot.SendCmd("switch", 0); return; }
        for (int step = 1; step <= Weapons.Length; step++)
        {
            int next = (ActiveSlot + step) % Weapons.Length;
            if (Weapons[next] != null)
            {
                SelectWeapon(next);
                return;
            }
        }
    }

    public void SelectWeapon(int slot)
    {
        if (slot < 0 || slot >= Weapons.Length || Weapons[slot] == null) return;
        ActiveSlot = slot;
        Changed?.Invoke();
    }

    public int CountAmmo(string ammoType)
    {
        int n = 0;
        foreach (ItemInstance item in Backpack)
            if (item.IsAmmo && item.Def.AmmoType == ammoType) n += item.Count;
        return n;
    }

    /// Забирает патроны из рюкзака (для перезарядки). Возвращает сколько взято.
    public int TakeAmmo(string ammoType, int amount)
    {
        int taken = 0;
        for (int i = Backpack.Count - 1; i >= 0 && taken < amount; i--)
        {
            ItemInstance item = Backpack[i];
            if (!item.IsAmmo || item.Def.AmmoType != ammoType) continue;
            int t = Mathf.Min(amount - taken, item.Count);
            item.Count -= t;
            taken += t;
            if (item.Count <= 0) Backpack.RemoveAt(i);
        }
        if (taken > 0) Changed?.Invoke();
        return taken;
    }

    /// Клиент по Wi-Fi: состояние инвентаря приходит с хоста
    public void ApplyNetState(ItemInstance[] weapons, List<ItemInstance> backpack, ItemInstance vest,
                              ItemInstance helmet, int activeSlot, bool isUsing, bool reloading)
    {
        for (int i = 0; i < Weapons.Length; i++) Weapons[i] = i < weapons.Length ? weapons[i] : null;
        Backpack.Clear();
        Backpack.AddRange(backpack);
        Vest = vest;
        Helmet = helmet;
        ActiveSlot = activeSlot;
        IsUsing = isUsing;
        NetReloading = reloading;
        Changed?.Invoke();
    }

    /// Смерть: всё, что есть, падает на землю
    public void DropEverything()
    {
        for (int i = 0; i < Weapons.Length; i++)
        {
            if (Weapons[i] == null) continue;
            Drop(Weapons[i]);
            Weapons[i] = null;
        }
        foreach (ItemInstance item in Backpack) Drop(item);
        Backpack.Clear();
        if (Vest != null) { Drop(Vest); Vest = null; }
        if (Helmet != null) { Drop(Helmet); Helmet = null; }
        Changed?.Invoke();
    }

    private void Drop(ItemInstance item)
    {
        if (LootManager.Instance != null) LootManager.Instance.Drop(item, transform.position);
    }
}
