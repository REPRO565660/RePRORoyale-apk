using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.Net;
using System.Net.Sockets;
using System.Text;
using UnityEngine;

/// Поиск комнат в локальной сети. Хост раз в секунду шлёт UDP-broadcast на порт 47787,
/// клиенты слушают тот же порт. Комната пропадает из списка, если не обновлялась 4 секунды.
public class LanDiscovery : MonoBehaviour
{
    public class Room
    {
        public string Address;
        public string Name;
        public string Map;
        public int Players;
        public int Max;
        public float LastSeen;
    }

    [Serializable]
    public class Beacon
    {
        public string name;
        public string map;
        public int players;
        public int max;
        public int version;
        public string game;
    }

    public event Action RoomsChanged;

    private readonly Dictionary<string, Room> rooms = new Dictionary<string, Room>();
    private readonly ConcurrentQueue<(string addr, string json)> inbox = new ConcurrentQueue<(string, string)>();
    private UdpClient listener;
    private UdpClient sender;
    private Beacon hosted;
    private float nextBeacon;

#if UNITY_ANDROID && !UNITY_EDITOR
    private AndroidJavaObject multicastLock;
#endif

    public bool IsListening => listener != null;

    /// Список комнат, отсортированный по адресу (порядок стабильный для кнопок «Подключиться к №»)
    public List<Room> SortedRooms()
    {
        var list = new List<Room>(rooms.Values);
        list.Sort((a, b) => string.CompareOrdinal(a.Address, b.Address));
        return list;
    }

    public void StartListening()
    {
        if (listener != null) return;
        AcquireMulticastLock();
        listener = new UdpClient();
        listener.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
        listener.Client.Bind(new IPEndPoint(IPAddress.Any, NetPorts.Discovery));
        BeginReceive();
    }

    public void StopListening()
    {
        try { listener?.Close(); } catch (Exception) { }
        listener = null;
        rooms.Clear();
        ReleaseMulticastLock();
        RoomsChanged?.Invoke();
    }

    /// Хост начинает объявлять свою комнату
    public void StartBeacon(string hostName, string map, int players, int max)
    {
        hosted = new Beacon { name = hostName, map = map, players = players, max = max, version = NetPorts.Version, game = NetPorts.Tag };
        if (sender == null) sender = new UdpClient { EnableBroadcast = true };
    }

    public void UpdateBeacon(int players)
    {
        if (hosted != null) hosted.players = players;
    }

    public void StopBeacon() => hosted = null;

    private void BeginReceive()
    {
        listener.BeginReceive(OnReceive, null);
    }

    private void OnReceive(IAsyncResult result)
    {
        try
        {
            var from = new IPEndPoint(IPAddress.Any, 0);
            byte[] data = listener.EndReceive(result, ref from);
            inbox.Enqueue((from.Address.ToString(), Encoding.UTF8.GetString(data)));
            BeginReceive();
        }
        catch (ObjectDisposedException) { }
        catch (Exception)
        {
            try { BeginReceive(); } catch (Exception) { }
        }
    }

    private void Update()
    {
        bool changed = false;

        while (inbox.TryDequeue(out var item))
        {
            try
            {
                Beacon b = JsonUtility.FromJson<Beacon>(item.json);
                if (b == null || b.version != NetPorts.Version || b.game != NetPorts.Tag) continue;
                if (!rooms.TryGetValue(item.addr, out Room r))
                {
                    r = new Room { Address = item.addr };
                    rooms[item.addr] = r;
                }
                r.Name = b.name;
                r.Map = b.map;
                r.Players = b.players;
                r.Max = b.max;
                r.LastSeen = Time.unscaledTime;
                changed = true;
            }
            catch (Exception) { }
        }

        List<string> expired = null;
        foreach (var kv in rooms)
            if (Time.unscaledTime - kv.Value.LastSeen > 4f) (expired ??= new List<string>()).Add(kv.Key);
        if (expired != null)
        {
            foreach (string key in expired) rooms.Remove(key);
            changed = true;
        }
        if (changed) RoomsChanged?.Invoke();

        if (hosted != null && sender != null && Time.unscaledTime >= nextBeacon)
        {
            nextBeacon = Time.unscaledTime + 1f;
            byte[] bytes = Encoding.UTF8.GetBytes(JsonUtility.ToJson(hosted));
            try { sender.Send(bytes, bytes.Length, new IPEndPoint(IPAddress.Broadcast, NetPorts.Discovery)); }
            catch (Exception) { }
        }
    }

    private void OnDestroy()
    {
        StopBeacon();
        try { sender?.Close(); } catch (Exception) { }
        StopListening();
    }

    // Android отбрасывает broadcast-пакеты, пока не включён multicast-lock
    private void AcquireMulticastLock()
    {
#if UNITY_ANDROID && !UNITY_EDITOR
        try
        {
            using var activity = new AndroidJavaClass("com.unity3d.player.UnityPlayer").GetStatic<AndroidJavaObject>("currentActivity");
            using var context = activity.Call<AndroidJavaObject>("getApplicationContext");
            using var wifi = context.Call<AndroidJavaObject>("getSystemService", "wifi");
            multicastLock = wifi.Call<AndroidJavaObject>("createMulticastLock", "reprorayale");
            multicastLock.Call("setReferenceCounted", false);
            multicastLock.Call("acquire");
        }
        catch (Exception e) { Debug.LogWarning("MulticastLock: " + e.Message); }
#endif
    }

    private void ReleaseMulticastLock()
    {
#if UNITY_ANDROID && !UNITY_EDITOR
        try
        {
            if (multicastLock != null && multicastLock.Call<bool>("isHeld")) multicastLock.Call("release");
            multicastLock?.Dispose();
            multicastLock = null;
        }
        catch (Exception) { }
#endif
    }
}
