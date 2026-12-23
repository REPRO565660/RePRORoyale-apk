using System;
using System.Net.Sockets;
using System.Threading;
using UnityEngine;
using UnityEngine.SceneManagement;

/// Клиент: подключается к хосту по TCP, получает лобби и данные матча.
/// Снимки мира, своего состояния и события лута кладутся в NetSession; матчем занимается NetMatch.
public class LanClient : MonoBehaviour
{
    public enum State { Idle, Connecting, InLobby, InMatch }

    public State Current { get; private set; } = State.Idle;
    public int MySlot { get; private set; } = -1;
    public string HostName { get; private set; } = "";
    public LobbyMsg Lobby { get; private set; }
    public int PingMs { get; private set; }
    public string Error { get; private set; } = "";

    /// Соединение потеряно или отклонено; reason — понятный текст
    public event Action<string> Disconnected;

    private NetConnection conn;
    private string playerName = "Игрок";
    private volatile TcpClient pendingTcp;
    private volatile string pendingError;
    private volatile bool connectDone;
    private float lastReceive;
    private float nextPing;

    public void Connect(string address, string name)
    {
        Close();
        playerName = string.IsNullOrWhiteSpace(name) ? "Игрок" : name.Trim();
        Error = "";
        Current = State.Connecting;
        pendingTcp = null;
        pendingError = null;
        connectDone = false;
        lastReceive = Time.unscaledTime;
        new Thread(() => ConnectThread(address)) { IsBackground = true }.Start();
    }

    private void ConnectThread(string address)
    {
        TcpClient c = new TcpClient();
        try
        {
            IAsyncResult ar = c.BeginConnect(address, NetPorts.Game, null, null);
            if (!ar.AsyncWaitHandle.WaitOne(6000)) throw new TimeoutException();
            c.EndConnect(ar);
            pendingTcp = c;
        }
        catch (TimeoutException)
        {
            try { c.Close(); } catch (Exception) { }
            pendingError = "Нет ответа от хоста. Проверьте адрес и Wi-Fi";
        }
        catch (Exception)
        {
            try { c.Close(); } catch (Exception) { }
            pendingError = "Не удалось подключиться";
        }
        connectDone = true;
    }

    private void Update()
    {
        if (Current == State.Idle) return;

        if (connectDone && conn == null)
        {
            if (pendingTcp == null) { Fail(pendingError ?? "Ошибка подключения"); return; }
            conn = new NetConnection(pendingTcp);
            pendingTcp = null;
            lastReceive = Time.unscaledTime;
            conn.Send("hello", new HelloMsg { version = NetPorts.Version, name = playerName });
        }
        if (conn == null) return;

        while (conn.Inbox.TryDequeue(out Envelope env))
        {
            lastReceive = Time.unscaledTime;
            Handle(env);
            if (Current == State.Idle) return;   // сообщение могло закрыть соединение
        }

        if (!conn.Connected) { Fail("Соединение с хостом потеряно"); return; }
        if (Time.unscaledTime - lastReceive > (NetSession.Active ? 20f : 6f)) { Fail("Хост не отвечает"); return; }

        if (Time.unscaledTime >= nextPing)
        {
            nextPing = Time.unscaledTime + 1f;
            conn.Send("ping", new PingMsg { ms = Environment.TickCount });
        }
    }

    private void Handle(Envelope env)
    {
        switch (env.t)
        {
            case "welcome":
            {
                WelcomeMsg w = JsonUtility.FromJson<WelcomeMsg>(env.j);
                MySlot = w.slot;
                HostName = w.hostName;
                Current = State.InLobby;
                break;
            }
            case "lobby":
                Lobby = JsonUtility.FromJson<LobbyMsg>(env.j);
                break;

            case "pong":
                PingMs = Environment.TickCount - JsonUtility.FromJson<PingMsg>(env.j).ms;
                break;

            case "start":
            {
                StartMsg s = JsonUtility.FromJson<StartMsg>(env.j);
                NetSession.Begin(false, s.you, s.names, s.bots, s.map);
                Current = State.InMatch;
                SceneManager.LoadScene(s.map);
                break;
            }
            case "init":
                NetSession.Init = JsonUtility.FromJson<InitMsg>(env.j);
                break;

            case "world":
                NetSession.World = JsonUtility.FromJson<WorldMsg>(env.j);
                break;

            case "self":
                NetSession.Self = JsonUtility.FromJson<SelfMsg>(env.j);
                break;

            case "loot":
                NetSession.LootEvents.Enqueue(JsonUtility.FromJson<LootEventMsg>(env.j));
                break;

            case "kick":
                Fail(JsonUtility.FromJson<KickMsg>(env.j).reason);
                break;
        }
    }

    public void Send(string type, object payload) => conn?.Send(type, payload);

    private void Fail(string reason)
    {
        Error = reason;
        Close();
        Disconnected?.Invoke(reason);
    }

    public void Close()
    {
        conn?.Dispose();
        conn = null;
        pendingTcp = null;
        Current = State.Idle;
        MySlot = -1;
        Lobby = null;
    }

    private void OnDestroy() => Close();
}
