using UnityEngine;

public enum ItemKind { Weapon, Ammo, Medkit, Bandage, Vest, Helmet }
public enum Rarity { Common, Rare, Epic }

/// Характеристики оружия. Названия вымышленные.
public class WeaponStats
{
    public string Name;
    public string AmmoType;     // "pistol", "rifle", "shotgun", "sniper"
    public float Damage;        // на одну пулю или дробину, до умножения на редкость
    public float Range;
    public float FireRate;      // выстрелов в секунду
    public bool Automatic;
    public float Spread;        // разброс, градусы
    public int Pellets = 1;     // дробин за выстрел
    public int MagSize;
    public float ReloadTime;
}

/// Вид предмета. Один на все экземпляры, поэтому хранится в каталоге.
public class ItemDef
{
    public string Id;
    public string Name;
    public ItemKind Kind;
    public WeaponStats Stats;   // только для оружия
    public string AmmoType;     // только для патронов
    public int MaxStack = 1;    // сколько штук в одном слоте рюкзака
    public int BoxSize = 1;     // сколько штук в одном предмете на земле
    public float Value;         // лечение (медикаменты) или базовая броня (жилет, шлем)
    public float UseTime;       // секунды на использование
    public Color Tint = Color.gray;
}

/// Конкретный предмет: у персонажа, в рюкзаке или на земле.
public class ItemInstance
{
    public ItemDef Def;
    public Rarity Grade;
    public int Count;           // патроны и медикаменты
    public int Mag;             // патроны в магазине (для оружия)

    public ItemInstance(ItemDef def, Rarity grade, int count = 1)
    {
        Def = def;
        Grade = grade;
        Count = count;
        Mag = def.Stats != null ? def.Stats.MagSize : 0;
    }

    public ItemKind Kind => Def.Kind;
    public bool IsWeapon => Def.Kind == ItemKind.Weapon;
    public bool IsAmmo => Def.Kind == ItemKind.Ammo;
    public bool IsHeal => Def.Kind == ItemKind.Medkit || Def.Kind == ItemKind.Bandage;
    public bool IsArmor => Def.Kind == ItemKind.Vest || Def.Kind == ItemKind.Helmet;

    /// Урон оружия по редкости
    public float DamageMultiplier => Grade switch { Rarity.Rare => 1.15f, Rarity.Epic => 1.3f, _ => 1f };

    /// Сколько защиты осталось; меньше нуля — новая вещь
    public float Left = -1f;
    public float ArmorLeft => Left < 0f ? ArmorValue : Left;

    /// Защита жилета и шлема по редкости
    public float ArmorValue => Def.Value * (Grade switch { Rarity.Rare => 1.5f, Rarity.Epic => 2f, _ => 1f });

    public string GradeName => Grade switch { Rarity.Rare => "редкий", Rarity.Epic => "эпический", _ => "обычный" };

    public string Title => (IsWeapon || IsArmor) ? $"{Def.Name} ({GradeName})" : Def.Name;

    public Color GradeColor => Grade switch
    {
        Rarity.Rare => new Color(0.3f, 0.6f, 1f),
        Rarity.Epic => new Color(0.7f, 0.4f, 1f),
        _ => new Color(0.9f, 0.9f, 0.9f),
    };
}

/// Каталог предметов прототипа. Все названия и значения вымышленные.
public static class ItemCatalog
{
    public static readonly WeaponStats PistolStats = new WeaponStats
    {
        Name = "Пистолет-9", AmmoType = "pistol", Damage = 24f, Range = 120f, FireRate = 4f,
        Automatic = false, Spread = 0.6f, Pellets = 1, MagSize = 12, ReloadTime = 1.6f
    };
    public static readonly WeaponStats RifleStats = new WeaponStats
    {
        Name = "Штурмовая-47", AmmoType = "rifle", Damage = 20f, Range = 150f, FireRate = 9f,
        Automatic = true, Spread = 1.2f, Pellets = 1, MagSize = 30, ReloadTime = 2.2f
    };
    public static readonly WeaponStats ShotgunStats = new WeaponStats
    {
        Name = "Дробовик-K", AmmoType = "shotgun", Damage = 10f, Range = 30f, FireRate = 1.2f,
        Automatic = false, Spread = 5f, Pellets = 8, MagSize = 6, ReloadTime = 2.8f
    };
    public static readonly WeaponStats SniperStats = new WeaponStats
    {
        Name = "Снайперка-X", AmmoType = "sniper", Damage = 90f, Range = 300f, FireRate = 0.9f,
        Automatic = false, Spread = 0.1f, Pellets = 1, MagSize = 5, ReloadTime = 3.2f
    };

    public static readonly ItemDef Pistol = new ItemDef { Id = "pistol", Name = "Пистолет-9", Kind = ItemKind.Weapon, Stats = PistolStats, Tint = new Color(0.2f, 0.2f, 0.2f) };
    public static readonly ItemDef Rifle = new ItemDef { Id = "rifle", Name = "Штурмовая-47", Kind = ItemKind.Weapon, Stats = RifleStats, Tint = new Color(0.3f, 0.3f, 0.2f) };
    public static readonly ItemDef Shotgun = new ItemDef { Id = "shotgun", Name = "Дробовик-K", Kind = ItemKind.Weapon, Stats = ShotgunStats, Tint = new Color(0.4f, 0.25f, 0.15f) };
    public static readonly ItemDef Sniper = new ItemDef { Id = "sniper", Name = "Снайперка-X", Kind = ItemKind.Weapon, Stats = SniperStats, Tint = new Color(0.15f, 0.25f, 0.3f) };

    public static readonly ItemDef AmmoPistol = new ItemDef { Id = "ammo_pistol", Name = "Патроны 9 мм", Kind = ItemKind.Ammo, AmmoType = "pistol", MaxStack = 120, BoxSize = 12, Tint = new Color(0.95f, 0.8f, 0.2f) };
    public static readonly ItemDef AmmoRifle = new ItemDef { Id = "ammo_rifle", Name = "Патроны 47", Kind = ItemKind.Ammo, AmmoType = "rifle", MaxStack = 180, BoxSize = 30, Tint = new Color(0.95f, 0.8f, 0.2f) };
    public static readonly ItemDef AmmoShotgun = new ItemDef { Id = "ammo_shotgun", Name = "Патроны 12К", Kind = ItemKind.Ammo, AmmoType = "shotgun", MaxStack = 36, BoxSize = 6, Tint = new Color(0.95f, 0.8f, 0.2f) };
    public static readonly ItemDef AmmoSniper = new ItemDef { Id = "ammo_sniper", Name = "Патроны X", Kind = ItemKind.Ammo, AmmoType = "sniper", MaxStack = 25, BoxSize = 5, Tint = new Color(0.95f, 0.8f, 0.2f) };

    public static readonly ItemDef Medkit = new ItemDef { Id = "medkit", Name = "Аптечка", Kind = ItemKind.Medkit, MaxStack = 3, Value = 60f, UseTime = 3f, Tint = new Color(0.9f, 0.2f, 0.2f) };
    public static readonly ItemDef Bandage = new ItemDef { Id = "bandage", Name = "Бинт", Kind = ItemKind.Bandage, MaxStack = 8, Value = 25f, UseTime = 1f, Tint = new Color(0.95f, 0.95f, 0.95f) };
    public static readonly ItemDef Vest = new ItemDef { Id = "vest", Name = "Бронежилет", Kind = ItemKind.Vest, Value = 50f, Tint = new Color(0.2f, 0.6f, 0.3f) };
    public static readonly ItemDef Helmet = new ItemDef { Id = "helmet", Name = "Шлем", Kind = ItemKind.Helmet, Value = 25f, Tint = new Color(0.25f, 0.25f, 0.3f) };

    public static readonly ItemDef[] Weapons = { Pistol, Rifle, Shotgun, Sniper };
    public static readonly ItemDef[] Ammo = { AmmoPistol, AmmoRifle, AmmoShotgun, AmmoSniper };

    /// Вид предмета по Id (для сетевого обмена); null, если такого нет
    public static ItemDef ById(string id)
    {
        foreach (ItemDef d in Weapons) if (d.Id == id) return d;
        foreach (ItemDef d in Ammo) if (d.Id == id) return d;
        ItemDef[] others = { Medkit, Bandage, Vest, Helmet };
        foreach (ItemDef d in others) if (d.Id == id) return d;
        return null;
    }
}
