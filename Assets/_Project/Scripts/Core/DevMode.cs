using System.Collections.Generic;
using System.Text;
using UnityEngine;
using UnityEngine.AI;

/// Режим разработчика: журнал ошибок и помощь для проверки игры. Включается в настройках.
/// Помощь (бессмертие и прочее) работает только в одиночной игре: по Wi-Fi все в равных условиях.
public static class DevMode
{
    public class Entry { public string Text, Trace; public int Count; public float At; }

    private static readonly List<Entry> log = new List<Entry>();
    private static bool god, ammo, peace, freeze, reveal;
    private static int weapon, place;

    public static bool On => GameSettings.Dev;
    public static bool Cheats => GameSettings.Dev && !NetSession.Active;

    public static bool God { get => god && Cheats; set => god = value; }
    public static bool Ammo { get => ammo && Cheats; set => ammo = value; }
    /// Боты никого не замечают
    public static bool Peace { get => peace && Cheats; set => peace = value; }
    public static bool ZoneFrozen { get => freeze && Cheats; set => freeze = value; }
    public static bool Reveal { get => reveal && Cheats; set => reveal = value; }

    /// Режим выключили: в следующий раз помощь не должна включиться сама
    public static void Off() => god = ammo = peace = freeze = reveal = false;

    // ---- Журнал ----

    public static int Errors { get; private set; }

    /// Ошибки собираются всегда: режим можно включить уже после того, как что-то сломалось
    [RuntimeInitializeOnLoadMethod(RuntimeInitializeLoadType.BeforeSceneLoad)]
    private static void Listen()
    {
        Application.logMessageReceived -= OnLog;
        Application.logMessageReceived += OnLog;
    }

    private static void OnLog(string text, string trace, LogType type)
    {
        if (type == LogType.Log || type == LogType.Warning) return;
        Errors++;
        string where = FirstLines(trace, 4);
        foreach (Entry e in log)
        {
            if (e.Text != text || e.Trace != where) continue;
            e.Count++;
            return;
        }
        if (log.Count >= 40) log.RemoveAt(log.Count - 1);      // первые ошибки важнее: остальные часто из-за них
        log.Add(new Entry { Text = text, Trace = where, Count = 1, At = Time.realtimeSinceStartup });
    }

    private static string FirstLines(string s, int n)
    {
        if (string.IsNullOrEmpty(s)) return "";
        int at = -1;
        for (int i = 0; i < n; i++)
        {
            at = s.IndexOf('\n', at + 1);
            if (at < 0) return s.Trim();
        }
        return s.Substring(0, at).Trim();
    }

    public static void ClearLog()
    {
        log.Clear();
        Errors = 0;
    }

    /// Последние ошибки для экрана
    public static string LogText(int max)
    {
        if (log.Count == 0) return "Ошибок нет";
        var sb = new StringBuilder();
        for (int i = log.Count - 1; i >= 0 && i >= log.Count - max; i--) Write(sb, log[i], 1);
        return sb.ToString();
    }

    private static void Write(StringBuilder sb, Entry e, int lines)
    {
        sb.Append(e.At.ToString("0")).Append(" с");
        if (e.Count > 1) sb.Append(", раз: ").Append(e.Count);
        sb.Append(": ").Append(e.Text).Append('\n');
        string t = FirstLines(e.Trace, lines);
        if (t.Length > 0) sb.Append("    ").Append(t.Replace("\n", "\n    ")).Append('\n');
    }

    private static string build;

    /// Номер сборки: файл кладёт GitHub Actions
    public static string Build
    {
        get
        {
            if (build != null) return build;
            TextAsset t = Resources.Load<TextAsset>("build");
            return build = t != null ? t.text.Trim() : "без номера";
        }
    }

    public static string Device =>
        SystemInfo.deviceModel + ", " + SystemInfo.operatingSystem + "\n" + SystemInfo.graphicsDeviceName + ", память " + SystemInfo.systemMemorySize + " МБ, экран "
        + Screen.width + "x" + Screen.height;

    /// Всё для сообщения об ошибке: копируется одной кнопкой
    public static string Report(string state)
    {
        var sb = new StringBuilder();
        sb.Append("RePRO Royale, сборка ").Append(Build).Append('\n').Append(Device).Append('\n').Append(state).Append("\nОшибок: ").Append(Errors).Append('\n');
        foreach (Entry e in log) Write(sb, e, 4);
        return sb.ToString();
    }

    // ---- Помощь в одиночной игре ----

    private static bool Ready(out MatchManager match, out ThirdPersonController player)
    {
        match = MatchManager.Instance;
        player = match != null ? match.Player : null;
        return Cheats && player != null && player.IsAlive && !match.Finished && !match.Intro;
    }

    public static void Restore()
    {
        if (!Ready(out _, out ThirdPersonController p)) return;
        p.Health.Heal(p.Health.MaxHealth);
        Inventory bag = p.GetComponent<Inventory>();
        var vest = new ItemInstance(ItemCatalog.Vest, Rarity.Epic);
        var helmet = new ItemInstance(ItemCatalog.Helmet, Rarity.Epic);
        if (p.Health.CurrentVest < vest.ArmorValue) bag.Add(vest);
        if (p.Health.CurrentHelmet < helmet.ArmorValue) bag.Add(helmet);
    }

    public static string NextWeapon => ItemCatalog.Weapons[weapon % ItemCatalog.Weapons.Length].Name;

    /// Выдаёт по очереди все виды оружия с патронами
    public static void GiveWeapon()
    {
        if (!Ready(out _, out ThirdPersonController p)) return;
        int i = weapon++ % ItemCatalog.Weapons.Length;
        Inventory bag = p.GetComponent<Inventory>();
        bag.Add(new ItemInstance(ItemCatalog.Weapons[i], Rarity.Epic));
        bag.Add(new ItemInstance(ItemCatalog.Ammo[i], Rarity.Common, ItemCatalog.Ammo[i].BoxSize * 3));
    }

    public static string NextPlace => IslandBuilder.PoiNames[place % IslandBuilder.PoiNames.Length];

    /// Переносит по очереди ко всем местам карты
    public static void Travel()
    {
        if (!Ready(out MatchManager m, out ThirdPersonController p) || m.Pois.Count == 0) return;
        int i = place++ % IslandBuilder.PoiNames.Length;
        if (i >= m.Pois.Count) return;
        CharacterController body = p.GetComponent<CharacterController>();
        body.enabled = false;       // иначе контроллер вернёт бойца на прежнее место
        p.transform.position = m.OpenGround(m.Pois[i]) + Vector3.up * 0.1f;
        body.enabled = true;
    }

    public static void ShrinkZone()
    {
        if (!Ready(out _, out _)) return;
        freeze = false;
        SafeZone.Instance.ShrinkNow();
    }

    /// Ставит трёх ближайших ботов перед игроком
    public static int CallBots()
    {
        if (!Ready(out MatchManager m, out ThirdPersonController p)) return 0;
        Vector3 at = p.transform.position;
        var bots = new List<Health>();
        foreach (Health h in m.Entities)
            if (!h.IsHuman && !h.IsDead) bots.Add(h);
        bots.Sort((a, b) => (a.transform.position - at).sqrMagnitude.CompareTo((b.transform.position - at).sqrMagnitude));
        int done = 0;
        for (int k = 0; k < 18 && done < 3 && done < bots.Count; k++)
        {
            float turn = (k + 1) / 2 * 20f * (k % 2 == 0 ? 1f : -1f);     // сначала впереди, потом всё дальше вбок и назад
            Vector3 want = at + Quaternion.Euler(0f, turn, 0f) * p.transform.forward * (14f + k % 3 * 4f);
            if (!NavMesh.SamplePosition(want, out NavMeshHit hit, 6f, NavMesh.AllAreas) || hit.position.y > 0.4f) continue;     // не на крышу
            if (bots[done].TryGetComponent(out NavMeshAgent agent) && agent.Warp(hit.position)) done++;
        }
        return done;
    }

    public static void Win()
    {
        if (!Ready(out MatchManager m, out ThirdPersonController p)) return;
        foreach (Health h in new List<Health>(m.Entities))
            if (h != p.Health) h.TakeDamage(9999f, BodyPart.Chest, p.Health);
    }
}
