using System.Collections;
using UnityEngine;

/// Стрельба активным оружием из инвентаря: хитскан, разброс, дробь, перезарядка патронами из рюкзака.
/// Используется и игроком, и ботами: луч задаёт вызывающий код.
public class Weapon : MonoBehaviour
{
    private Inventory inventory;
    private ItemInstance reloading;
    private float nextShot;

    public ItemInstance Item => inventory != null ? inventory.ActiveWeapon : null;
    public WeaponStats Stats => Item != null ? Item.Def.Stats : null;
    public bool Automatic => Stats != null && Stats.Automatic;
    public int Ammo => Item != null ? Item.Mag : 0;
    public int Reserve => Stats != null ? inventory.CountAmmo(Stats.AmmoType) : 0;
    public bool IsReloading => inventory != null && inventory.Mirror
        ? inventory.NetReloading
        : (reloading != null && reloading == Item);

    private void Awake()
    {
        inventory = GetComponent<Inventory>();
    }

    public bool TryFire(Ray aim, Health owner)
    {
        ItemInstance w = Item;
        if (w == null || IsReloading || owner == null || Time.time < nextShot) return false;
        if (inventory.Mirror)
        {
            // Клиент по Wi-Fi: выстрел считает хост, здесь только темп и отправка луча
            nextShot = Time.time + 1f / w.Def.Stats.FireRate;
            NetRoot.SendShot(aim);
            return true;
        }
        if (w.Mag <= 0)
        {
            Reload();
            return false;
        }

        WeaponStats s = w.Def.Stats;
        w.Mag--;
        nextShot = Time.time + 1f / s.FireRate;
        float damage = s.Damage * w.DamageMultiplier;

        for (int i = 0; i < s.Pellets; i++)
        {
            Vector3 dir = Quaternion.Euler(Random.Range(-s.Spread, s.Spread), Random.Range(-s.Spread, s.Spread), 0f) * aim.direction;
            ShootRay(new Ray(aim.origin, dir), s.Range, damage, owner);
        }
        return true;
    }

    public void Reload()
    {
        ItemInstance w = Item;
        if (inventory.Mirror) { NetRoot.SendCmd("reload", 0); return; }
        if (w == null || IsReloading || w.Mag >= w.Def.Stats.MagSize || Reserve <= 0) return;
        reloading = w;
        StartCoroutine(ReloadRoutine(w));
    }

    private IEnumerator ReloadRoutine(ItemInstance w)
    {
        yield return new WaitForSeconds(w.Def.Stats.ReloadTime);
        if (w == Item)
        {
            int need = w.Def.Stats.MagSize - w.Mag;
            w.Mag += inventory.TakeAmmo(w.Def.Stats.AmmoType, need);
        }
        if (reloading == w) reloading = null;
    }

    private static void ShootRay(Ray ray, float range, float damage, Health owner)
    {
        RaycastHit[] hits = Physics.RaycastAll(ray, range);
        System.Array.Sort(hits, (a, b) => a.distance.CompareTo(b.distance));

        foreach (RaycastHit h in hits)
        {
            if (h.collider.TryGetComponent(out Hitbox box))
            {
                if (box.Owner == owner) continue;     // свой хитбокс не блокирует
                box.Owner.TakeDamage(damage, box.Part, owner);
                return;
            }
            // Корпус персонажа (CharacterController) не блокирует выстрел, стена и ящик — блокируют
            if (h.collider.GetComponentInParent<Health>() != null) continue;
            return;
        }
    }
}
