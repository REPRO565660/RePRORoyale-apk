using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.Net;
using System.Net.Sockets;
using System.Threading;
using UnityEngine;

/// Хост матча по Wi-Fi: принимает TCP-соединения, ведёт лобби, запускает матч и пересылает игровые сообщения.
/// Хост — участник с индексом 0; подключившиеся получают индексы 1, 2, … в порядке входа.
public class LanHost : MonoBehaviour
{
    public class Peer
    {
        public int Slot = -1;         // номер в лобби; -1, пока не пришёл hello
        public string Name = "";
        public int EntityIndex = -1;  // индекс персонажа в матче
        public bool InMatch;
        public float LastSeen;
        public NetConnection Conn;
    }

    public bool Hosting { get; private set; }
    public bool InMatch { get; private set; }
    public string HostName { get; private set; } = "";
    public string MapName { get; private set; } = "";
    public int BotCount { get; set; } = 10;     // выбирает хост в лобби
    public IReadOnlyList<Peer> Peers => peers;

    public int PlayerCount
    {
        get
        {
            int n = 1;
            foreach (Peer p in peers) if (p.Slot >= 0) n++;
            return n;
        }
    }

    /// Игровое сообщение от человека в матче
    public event Action<Peer, Envelope> MatchMessage;
    /// Человек в матче отключился: аргумент — индекс его персонажа
    public event Action<int> PeerLeft;

    private readonly List<Peer> peers = new List<Peer>();
    private readonly ConcurrentQueue<TcpClient> accepted = new ConcurrentQueue<TcpClient>();
    private TcpListener listener;
    private float nextLobbySend;

    public bool Open(string hostName, string map)
    {
        Close();
        try
        {
            listener = new TcpListener(IPAddress.Any, NetPorts.Game);
            listener.Start();
        }
        catch (Exception e)
        {
            Debug.LogWarning("Не удалось открыть порт " + NetPorts.Game + ": " + e.Message);
            listener = null;
            return false;
        }

        HostName = string.IsNullOrWhiteSpace(hostName) ? "Игрок" : hostName.Trim();
        MapName = map;
        Hosting = true;
        TcpListener l = listener;
        new Thread(() => AcceptLoop(l)) { IsBackground = true }.Start();
        NetRoot.Instance.Discovery.StartBeacon(HostName, map, 1, NetLimits.MaxHumans);
        return true;
    }

    private void AcceptLoop(TcpListener l)
    {
        try
        {
            while (true) accepted.Enqueue(l.AcceptTcpClient());
        }
        catch (Exception) { }   // listener остановлен в Close()
    }

    public void Close()
    {
        Hosting = false;
        InMatch = false;
        try { listener?.Stop(); } catch (Exception) { }
        listener = null;
        foreach (Peer p in peers) p.Conn?.Dispose();
        peers.Clear();
        while (accepted.TryDequeue(out TcpClient c)) { try { c.Close(); } catch (Exception) { } }
        NetRoot.Instance?.Discovery?.StopBeacon();
    }

    private void Update()
    {
        if (!Hosting) return;

        while (accepted.TryDequeue(out TcpClient tcp))
        {
            if (peers.Count >= NetLimits.MaxHumans - 1)
            {
                try { tcp.Close(); } catch (Exception) { }
                continue;
            }
            peers.Add(new Peer { Conn = new NetConnection(tcp), LastSeen = Time.unscaledTime });
        }

        for (int i = peers.Count - 1; i >= 0; i--)
        {
            Peer p = peers[i];
            bool drop = false;
            while (!drop && p.Conn.Inbox.TryDequeue(out Envelope env))
            {
                p.LastSeen = Time.unscaledTime;
                try { if (!Handle(p, env)) drop = true; }
                catch (Exception e) { Debug.LogWarning("Сообщение от участника: " + e.Message); }
            }
            // Сначала письма, потом срок: после загрузки сцены они уже лежат в очереди
            drop |= !p.Conn.Connected || Time.unscaledTime - p.LastSeen > (InMatch ? 20f : 8f);
            if (drop) Drop(i);
        }

        NetRoot.Instance?.Discovery?.UpdateBeacon(PlayerCount);
        if (!InMatch && Time.unscaledTime >= nextLobbySend)
        {
            nextLobbySend = Time.unscaledTime + 0.5f;
            SendLobby();
        }
    }

    /// Возвращает false, если соединение нужно закрыть
    private bool Handle(Peer p, Envelope env)
    {
        switch (env.t)
        {
            case "hello":
            {
                HelloMsg h = JsonUtility.FromJson<HelloMsg>(env.j);
                if (p.Slot >= 0) return true;
                if (h == null || h.version != NetPorts.Version)
                {
                    p.Conn.Send("kick", new KickMsg { reason = "Несовместимая версия игры" });
                    return false;
                }
                if (InMatch)
                {
                    p.Conn.Send("kick", new KickMsg { reason = "Матч уже идёт" });
                    return false;
                }
                int slot = FreeSlot();
                if (slot < 0)
                {
                    p.Conn.Send("kick", new KickMsg { reason = "Матч заполнен" });
                    return false;
                }
                p.Slot = slot;
                string name = string.IsNullOrWhiteSpace(h.name) ? "Игрок" + slot : h.name.Trim();
                p.Name = name.Length > 16 ? name.Substring(0, 16) : name;
                p.Conn.Send("welcome", new WelcomeMsg { slot = slot, hostName = HostName, map = MapName });
                return true;
            }
            case "ping":
                p.Conn.Send("pong", JsonUtility.FromJson<PingMsg>(env.j));
                return true;

            case "input":
            case "shot":
            case "cmd":
                if (InMatch && p.InMatch) MatchMessage?.Invoke(p, env);
                return true;

            default:
                return true;
        }
    }

    private int FreeSlot()
    {
        for (int s = 1; s < NetLimits.MaxHumans; s++)
        {
            bool taken = false;
            foreach (Peer p in peers) if (p.Slot == s) { taken = true; break; }
            if (!taken) return s;
        }
        return -1;
    }

    private void Drop(int index)
    {
        Peer p = peers[index];
        peers.RemoveAt(index);
        p.Conn?.Dispose();
        if (p.InMatch && p.EntityIndex > 0) PeerLeft?.Invoke(p.EntityIndex);
    }

    private void SendLobby()
    {
        var list = new List<LobbyEntry> { new LobbyEntry { name = HostName, slot = 0 } };
        foreach (Peer p in peers)
            if (p.Slot >= 0) list.Add(new LobbyEntry { name = p.Name, slot = p.Slot });

        var msg = new LobbyMsg { players = list.ToArray(), bots = BotCount };
        foreach (Peer p in peers)
            if (p.Slot >= 0 && !p.InMatch) p.Conn.Send("lobby", msg);
    }

    /// Старт матча: назначает индексы персонажей и рассылает каждому его индекс.
    /// Возвращает имена людей по индексам (или null, если старт невозможен). bots — сколько ботов добавить.
    public string[] StartMatch(int botCount, out int bots)
    {
        bots = 0;
        if (!Hosting || InMatch) return null;
        InMatch = true;
        NetRoot.Instance?.Discovery?.StopBeacon();

        var names = new List<string> { HostName };
        int index = 1;
        foreach (Peer p in peers)
        {
            if (p.Slot < 0) continue;
            p.EntityIndex = index++;
            p.InMatch = true;
            names.Add(p.Name);
        }

        bots = Mathf.Clamp(botCount, 0, NetLimits.MaxEntities - names.Count);
        if (names.Count + bots < 2) bots = 1;      // одному матч не закончить
        string[] arr = names.ToArray();
        foreach (Peer p in peers)
        {
            if (!p.InMatch) continue;
            p.Conn.Send("start", new StartMsg { map = MapName, you = p.EntityIndex, bots = bots, names = arr });
        }
        return arr;
    }

    /// Рассылка всем участникам матча: JSON сериализуется один раз
    public void Broadcast(string type, object payload)
    {
        string json = JsonUtility.ToJson(payload);
        foreach (Peer p in peers)
            if (p.InMatch) p.Conn.SendJson(type, json);
    }

    private void OnDestroy() => Close();
}
