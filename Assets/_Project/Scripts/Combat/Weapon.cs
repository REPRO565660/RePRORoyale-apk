using System.Collections;
using UnityEngine;

/// Стрельба активным оружием из инвентаря: хитскан, разброс, дробь, перезарядка патронами из рюкзака.
/// Используется и игроком, и ботами: луч задаёт вызывающий код.
public class Weapon : MonoBehaviour
{
    private Inventory inventory;
    private ItemInstance reloading;
    private SoldierModel model;

    public Transform MuzzleOverride { get; set; }      // дуло в руках от первого лица
    public float MuzzleScale { get; set; } = 1f;
    public bool Precise { get; set; }                  // стрельба через прицел: разброс меньше
    public int ShotCount { get; private set; }         // счётчик выстрелов для показа по Wi-Fi
    private float nextShot;

    public ItemInstance Item => inventory != null ? inventory.ActiveWeapon : null;
    public WeaponStats Stats => Item != null ? Item.Def.Stats : null;
    public bool Automatic => Stats != null && Stats.Automatic;
    public int Ammo => Item != null ? Item.Mag : 0;
    public int Reserve => Stats != null ? inventory.CountAmmo(Stats.AmmoType) : 0;
    public bool IsReloading => inventory != null && inventory.Mirror
        ? inventory.NetReloading
        : (reloading != null && reloading == Item);

    private void Awake() => Bind();

    /// Связь с инвентарём; отдельно — для снимков в редакторе, где Awake не вызывается
    public void Bind() => inventory = GetComponent<Inventory>();

    public bool TryFire(Ray aim, Health owner, float slack = 0f)
    {
        ItemInstance w = Item;
        if (w == null || IsReloading || owner == null || Time.time < nextShot - slack) return false;
        if (inventory.Mirror)
        {
            // Клиент по Wi-Fi: выстрел считает хост, здесь только темп и отправка луча
            if (w.Mag <= 0)
            {
                nextShot = Time.time + 0.4f;
                Reload();
                return false;
            }
            w.Mag--;        // до следующего снимка с хоста
            nextShot = Time.time + 1f / w.Def.Stats.FireRate;
            NetRoot.SendShot(aim, Precise);
            ShowMuzzle(w, owner, aim.direction);
            ShootRay(aim, w.Def.Stats.Range, 0f, owner, true);      // только показ, урон считает хост
            return true;
        }
        bool endless = owner.IsHuman && DevMode.Ammo;
        if (endless && w.Mag <= 0) w.Mag = w.Def.Stats.MagSize;
        if (w.Mag <= 0)
        {
            Reload();
            return false;
        }

        WeaponStats s = w.Def.Stats;
        if (!endless) w.Mag--;
        nextShot = Mathf.Max(nextShot, Time.time - slack) + 1f / s.FireRate;
        float damage = s.Damage * w.DamageMultiplier;
        float spread = s.Spread * (Precise ? (s.Pellets > 1 ? 0.8f : 0.35f) : 1f);
        ShowMuzzle(w, owner, aim.direction);

        for (int i = 0; i < s.Pellets; i++)
        {
            Vector3 dir = Quaternion.Euler(Random.Range(-spread, spread), Random.Range(-spread, spread), 0f) * aim.direction;
            ShootRay(new Ray(aim.origin, dir), s.Range, damage, owner, false);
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

    private void ShowMuzzle(ItemInstance w, Health owner, Vector3 dir)
    {
        ShotCount++;
        if (model == null) model = GetComponent<SoldierModel>();
        if (model != null) model.Fire();
        Transform m = MuzzleOverride != null ? MuzzleOverride : model != null ? model.Muzzle : transform;
        muzzle = m.position;
        CombatFx.Get().Muzzle(owner, w.Def.Id, muzzle, dir, MuzzleOverride != null, MuzzleOverride != null ? MuzzleScale : 1f);
    }

    private Vector3 muzzle;

    /// Луч пули. visualOnly — на клиенте по Wi-Fi: показать попадание, урон не наносить.
    private void ShootRay(Ray ray, float range, float damage, Health owner, bool visualOnly)
    {
        RaycastHit[] hits = Physics.RaycastAll(ray, range);
        System.Array.Sort(hits, (a, b) => a.distance.CompareTo(b.distance));
        CombatFx fx = CombatFx.Get();

        foreach (RaycastHit h in hits)
        {
            if (h.collider.TryGetComponent(out Hitbox box))
            {
                if (box.Owner == owner) continue;     // свой хитбокс не блокирует
                fx.Tracer(muzzle, h.point);
                fx.HitBody(h.point, ray.direction);
                if (!visualOnly) box.Owner.TakeDamage(damage, box.Part, owner);
                return;
            }
            // Корпус персонажа (CharacterController) не блокирует выстрел, стена и ящик — блокируют
            if (h.collider.GetComponentInParent<Health>() != null) continue;
            fx.Tracer(muzzle, h.point);
            bool ground = h.normal.y > 0.7f && h.point.y < 0.1f;
            fx.Impact(h.point, h.normal, ground ? new Color(0.36f, 0.30f, 0.21f, 0.5f) : new Color(0.62f, 0.58f, 0.52f, 0.5f), !ground);
            return;
        }
        fx.Tracer(muzzle, ray.origin + ray.direction * Mathf.Min(range, 160f));
    }
}
