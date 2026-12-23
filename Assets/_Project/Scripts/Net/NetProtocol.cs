using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.Net.Sockets;
using System.Text;
using System.Threading;
using UnityEngine;

public static class NetPorts
{
    public const int Discovery = 47787;        // UDP: объявление матчей (отдельно от Tactical Strike)
    public const int Game = 7787;              // TCP: лобби и игра
    public const int Version = 2;              // несовместимые версии отклоняются при подключении
    public const string Tag = "reprorayale";   // метка в UDP-объявлении, чтобы не путать игры
}

public static class NetLimits
{
    public const int MaxHumans = 16;   // по документу: 4–16 игроков
    public const int MaxEntities = 30; // люди и боты вместе
}

// ---- Сообщения. JsonUtility понимает только простые [Serializable]-классы (без double и словарей). ----

[Serializable] public class Envelope { public string t; public string j; }
[Serializable] public class HelloMsg { public int version; public string name; }
[Serializable] public class WelcomeMsg { public int slot; public string hostName; public string map; }
[Serializable] public class KickMsg { public string reason; }
[Serializable] public class PingMsg { public int ms; }
[Serializable] public class LobbyEntry { public string name; public int slot; }
[Serializable] public class LobbyMsg { public LobbyEntry[] players; public int bots; }
[Serializable] public class StartMsg { public string map; public int you; public int bots; public string[] names; }
[Serializable] public class InputMsg { public float x, y, z, yaw; public bool crouch; }
[Serializable] public class ShotMsg { public float ox, oy, oz, dx, dy, dz; public bool aim; }
[Serializable] public class CmdMsg { public string kind; public int value; }

/// Предмет на земле: точка и содержимое, чтобы клиент создал такой же
[Serializable]
public class LootEntry
{
    public int id;
    public float x, y, z;     // точка на земле (без подъёма куба)
    public string def;        // Id вида предмета из ItemCatalog
    public int grade, count, mag;
}

/// Один раз при старте матча: точки спавна и весь лут
[Serializable] public class InitMsg { public Vector3[] spawns; public LootEntry[] loot; }

/// Изменение лута: kind = add / del / upd
[Serializable] public class LootEventMsg { public string kind; public LootEntry loot; public int id; public int count; }

[Serializable]
public class EntityState
{
    public int i;              // индекс участника
    public float x, y, z, r;   // позиция и поворот по Y
    public bool a;             // жив
    public float h;            // здоровье
    public string w;           // Id оружия в руках
    public bool c;             // присел
    public int k = -1;         // кто нанёс последний урон: индекс участника, −1 — зона
    public int s;              // счётчик выстрелов: по нему клиент рисует стрельбу
}

/// Снимок мира: 10 раз в секунду всем игрокам
[Serializable]
public class WorldMsg
{
    public float zx, zz, zr, zt;   // центр зоны, радиус, секунд до сужения
    public int zp;                 // номер фазы
    public float nx, nz, nr;       // следующий круг
    public EntityState[] e;
}

/// Предмет в снимке; def пустой — слот пуст
[Serializable] public class ItemMsg { public string def; public int grade, count, mag; }

/// Состояние своего персонажа: 10 раз в секунду, только этому игроку
[Serializable]
public class SelfMsg
{
    public float hp, vestHp, helmetHp;
    public int kills, place, active;
    public int by = -1;        // кто нанёс последний урон, −1 — зона
    public bool won, matchOver, reloading, isUsing;
    public ItemMsg[] weapons;
    public ItemMsg[] backpack;
    public ItemMsg vest, helmet;
}

/// Сетевой матч, который переживает смену сцены (лобби → матч). Заполняется перед загрузкой сцены.
public static class NetSession
{
    public static bool Active;
    public static bool IsHost;
    public static int You;                              // индекс своего персонажа
    public static string[] Names = new string[0];       // люди по индексам (хост — 0)
    public static int BotCount;
    public static string Map = "";
    public static InitMsg Init;                         // точки спавна и лут, приходят хосту после сборки карты
    public static WorldMsg World;                       // последний снимок мира
    public static SelfMsg Self;                         // последнее состояние своего персонажа
    public static readonly Queue<LootEventMsg> LootEvents = new Queue<LootEventMsg>();

    public static void Begin(bool host, int you, string[] names, int bots, string map)
    {
        Active = true;
        IsHost = host;
        You = you;
        Names = names ?? new string[0];
        BotCount = bots;
        Map = map;
        Clear();
    }

    public static void Reset()
    {
        Active = false;
        IsHost = false;
        You = 0;
        Names = new string[0];
        BotCount = 0;
        Map = "";
        Clear();
    }

    private static void Clear()
    {
        Init = null;
        World = null;
        Self = null;
        LootEvents.Clear();
    }
}

/// которую главный поток разбирает в Update. Отправка потокобезопасна (lock).
/// Кадр: 4 байта длины (big-endian) + UTF-8 JSON конверта {t, j}.
public class NetConnection : IDisposable
{
    private readonly TcpClient tcp;
    private readonly NetworkStream stream;
    private readonly object writeLock = new object();

    public readonly ConcurrentQueue<Envelope> Inbox = new ConcurrentQueue<Envelope>();
    public bool Connected { get; private set; } = true;

    public NetConnection(TcpClient client)
    {
        tcp = client;
        tcp.NoDelay = true;
        tcp.SendTimeout = 1500;     // пропавший телефон не должен останавливать игру хоста
        stream = tcp.GetStream();
        new Thread(ReadLoop) { IsBackground = true }.Start();
    }

    private void ReadLoop()
    {
        try
        {
            byte[] header = new byte[4];
            while (Connected)
            {
                if (!ReadExact(header, 4)) break;
                int len = (header[0] << 24) | (header[1] << 16) | (header[2] << 8) | header[3];
                if (len <= 0 || len > 1 << 20) break;          // защита от мусора в потоке
                byte[] body = new byte[len];
                if (!ReadExact(body, len)) break;
                Inbox.Enqueue(JsonUtility.FromJson<Envelope>(Encoding.UTF8.GetString(body)));
            }
        }
        catch (Exception) { }
        Connected = false;
    }

    private bool ReadExact(byte[] buffer, int count)
    {
        int offset = 0;
        while (offset < count)
        {
            int read = stream.Read(buffer, offset, count - offset);
            if (read <= 0) return false;
            offset += read;
        }
        return true;
    }

    public void Send(string type, object payload)
        => SendJson(type, payload == null ? "{}" : JsonUtility.ToJson(payload));

    /// Отправка уже сериализованного payload (нужна для рассылки снимков одним JSON)
    public void SendJson(string type, string json)
    {
        if (!Connected) return;
        byte[] bytes = Encoding.UTF8.GetBytes(JsonUtility.ToJson(new Envelope { t = type, j = json }));
        byte[] header = { (byte)(bytes.Length >> 24), (byte)(bytes.Length >> 16), (byte)(bytes.Length >> 8), (byte)bytes.Length };
        try
        {
            lock (writeLock)
            {
                stream.Write(header, 0, 4);
                stream.Write(bytes, 0, bytes.Length);
            }
        }
        catch (Exception)
        {
            Connected = false;
        }
    }

    public void Dispose()
    {
        Connected = false;
        try { tcp.Close(); } catch (Exception) { }
    }
}
