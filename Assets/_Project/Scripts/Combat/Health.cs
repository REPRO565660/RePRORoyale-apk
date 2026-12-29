using UnityEngine;

public enum BodyPart { Head, Chest, Limb, Zone }

/// Здоровье и броня персонажа. Жилет защищает корпус, шлем — голову.
/// Урон зоны (BodyPart.Zone) броню игнорирует. По Wi-Fi на клиенте значения приходят с хоста (ApplyNet).
public class Health : MonoBehaviour
{
    [SerializeField] private float maxHealth = 100f;

    public float MaxHealth => maxHealth;
    public float CurrentHealth { get; private set; }
    public float CurrentVest { get; private set; }
    public float CurrentHelmet { get; private set; }
    public bool IsDead => CurrentHealth <= 0f;
    public Health LastAttacker { get; private set; }

    public bool IsHuman;      // человек (игрок на телефоне или по Wi-Fi), а не бот
    public int Kills;         // убийств в матче
    public int Place;         // место, когда выбыл или победил; 0, пока матч идёт
    public bool Won;
    public float AimHeight = 1.2f;   // куда целятся боты: у присевшего ниже

    public event System.Action<Health> Died;
    public event System.Action Changed;

    /// Любое попадание в матче: (кто пострадал, урон, часть тела, кто стрелял). Для эффектов и HUD.
    public static event System.Action<Health, float, BodyPart, Health> AnyDamage;
    /// Любая смерть: (кто погиб, последнее попадание в голову)
    public static event System.Action<Health, bool> AnyDeath;

    private void Awake()
    {
        CurrentHealth = maxHealth;
    }

    public void Heal(float amount)
    {
        if (IsDead) return;
        CurrentHealth = Mathf.Min(maxHealth, CurrentHealth + amount);
        Changed?.Invoke();
    }

    public void EquipVest(float armor)
    {
        CurrentVest = armor;
        Changed?.Invoke();
    }

    public void EquipHelmet(float armor)
    {
        CurrentHelmet = armor;
        Changed?.Invoke();
    }

    /// Клиент по Wi-Fi: состояние приходит с хоста. Урон и смерть здесь не считаются.
    public void ApplyNet(float hp, float vest, float helmet, int kills, int place, bool won, Health by)
    {
        float lost = CurrentHealth - hp;
        bool wasAlive = !IsDead;
        CurrentHealth = hp;
        LastAttacker = by;
        CurrentVest = vest;
        CurrentHelmet = helmet;
        Kills = kills;
        Place = place;
        Won = won;
        Changed?.Invoke();
        if (lost > 0.5f && wasAlive) AnyDamage?.Invoke(this, lost, BodyPart.Chest, by);
        if (wasAlive && IsDead) AnyDeath?.Invoke(this, false);
    }

    /// Клиент по Wi-Fi: только здоровье (для других игроков и ботов)
    public void SetNetHp(float hp, Health by)
    {
        float lost = IsDead ? 0f : CurrentHealth - hp;
        bool died = !IsDead && hp <= 0f;
        CurrentHealth = hp;
        LastAttacker = by;
        if (lost > 0.5f && by != null) AnyDamage?.Invoke(this, lost, BodyPart.Chest, by);
        if (died) AnyDeath?.Invoke(this, false);
    }

    /// Возвращает фактический урон. attacker может быть null (зона).
    public float TakeDamage(float amount, BodyPart part, Health attacker)
    {
        if (IsDead || IsHuman && DevMode.God) return 0f;

        float mult = part switch
        {
            BodyPart.Head => 2.5f,
            BodyPart.Chest => 1f,
            BodyPart.Zone => 1f,
            _ => 0.75f,
        };
        float dmg = amount * mult;

        if (part == BodyPart.Head && CurrentHelmet > 0f)
        {
            float absorbed = Mathf.Min(CurrentHelmet, dmg * 0.5f);
            CurrentHelmet -= absorbed;
            dmg -= absorbed;
        }
        else if (part == BodyPart.Chest && CurrentVest > 0f)
        {
            float absorbed = Mathf.Min(CurrentVest, dmg * 0.5f);
            CurrentVest -= absorbed;
            dmg -= absorbed;
        }

        CurrentHealth = Mathf.Max(0f, CurrentHealth - dmg);
        LastAttacker = attacker;
        Changed?.Invoke();
        AnyDamage?.Invoke(this, dmg, part, attacker);

        if (IsDead)
        {
            Died?.Invoke(this);
            AnyDeath?.Invoke(this, part == BodyPart.Head);
        }
        return dmg;
    }
}

/// Коллайдер-триггер части тела. Висит на дочерних объектах персонажа.
public class Hitbox : MonoBehaviour
{
    public BodyPart Part;
    public Health Owner;
}
