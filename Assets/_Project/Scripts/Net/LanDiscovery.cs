using System;
using System.Collections.Concurrent;
using System.Reflection;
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
    private object multicastLock; // AndroidJavaObject; вызовы через JniCall, модуль JNI компилятор не видит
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
            Type classType = Type.GetType("UnityEngine.AndroidJavaClass, UnityEngine.AndroidJNIModule");
            Type objectType = Type.GetType("UnityEngine.AndroidJavaObject, UnityEngine.AndroidJNIModule");
            if (classType == null || objectType == null)
            {
                Debug.LogWarning("MulticastLock: модуль JNI недоступен");
                return;
            }
            object player = Activator.CreateInstance(classType, "com.unity3d.player.UnityPlayer");
            object activity = JniCall.Static(player, "currentActivity", objectType);
            object context = JniCall.Call(activity, "getApplicationContext", objectType);
            object wifi = JniCall.Call(context, "getSystemService", objectType, "wifi");
            multicastLock = JniCall.Call(wifi, "createMulticastLock", objectType, "reprorayale");
            JniCall.Void(multicastLock, "setReferenceCounted", false);
            JniCall.Void(multicastLock, "acquire");
            (wifi as IDisposable)?.Dispose();
            (context as IDisposable)?.Dispose();
            (activity as IDisposable)?.Dispose();
            (player as IDisposable)?.Dispose();
        }
        catch (Exception e) { Debug.LogWarning("MulticastLock: " + e.Message); }
#endif
    }

    private void ReleaseMulticastLock()
    {
#if UNITY_ANDROID && !UNITY_EDITOR
        try
        {
            if (multicastLock != null)
            {
                if ((bool)JniCall.Call(multicastLock, "isHeld", typeof(bool))) JniCall.Void(multicastLock, "release");
                (multicastLock as IDisposable)?.Dispose();
            }
        }
        catch (Exception) { }
        multicastLock = null;
#endif
    }
}

#if UNITY_ANDROID && !UNITY_EDITOR
/// Вызовы AndroidJavaObject и AndroidJavaClass через рефлексию: тип лежит в модуле JNI,
/// который компилятор при сборке скриптов не видит (CS1069).
static class JniCall
{
    public static object Call(object target, string method, Type returnType, params object[] args)
    {
        MethodInfo generic = FindMethod(target.GetType(), "Call", 2, true);
        return generic.MakeGenericMethod(returnType).Invoke(target, new object[] { method, args });
    }

    public static object Static(object target, string field, Type returnType)
    {
        MethodInfo generic = FindMethod(target.GetType(), "GetStatic", 1, true);
        return generic.MakeGenericMethod(returnType).Invoke(target, new object[] { field });
    }

    public static void Void(object target, string method, params object[] args)
    {
        MethodInfo plain = FindMethod(target.GetType(), "Call", 2, false);
        plain.Invoke(target, new object[] { method, args });
    }

    private static MethodInfo FindMethod(Type type, string name, int paramCount, bool generic)
    {
        foreach (MethodInfo m in type.GetMethods(BindingFlags.Public | BindingFlags.Instance))
        {
            if (m.Name != name || m.IsGenericMethodDefinition != generic) continue;
            if (m.GetParameters().Length != paramCount) continue;
            if (m.GetParameters()[0].ParameterType != typeof(string)) continue;     // есть перегрузки с IntPtr
            if (generic && (m.GetGenericArguments().Length != 1 || m.ReturnType == typeof(void))) continue;
            if (!generic && m.ReturnType != typeof(void)) continue;
            return m;
        }
        throw new MissingMethodException(type.FullName, name);
    }
}
#endif
