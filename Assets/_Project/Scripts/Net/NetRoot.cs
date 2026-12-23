using UnityEngine;
using UnityEngine.SceneManagement;

/// Корень сети. Живёт между сценами и создаётся сам при запуске (на сцены ничего добавлять не нужно).
/// Держит хост или клиента и переходы между меню, лобби и матчем.
public class NetRoot : MonoBehaviour
{
    // Имена сцен из Build Settings
    public const string MenuScene = "MainMenu";
    public const string LobbyScene = "LanLobby";
    public const string MatchScene = "Island_Map01";

    public static NetRoot Instance { get; private set; }

    public LanDiscovery Discovery { get; private set; }
    public LanHost Host { get; private set; }
    public LanClient Client { get; private set; }
    public string LastError { get; set; } = "";

    [RuntimeInitializeOnLoadMethod(RuntimeInitializeLoadType.BeforeSceneLoad)]
    private static void Boot()
    {
        if (Instance == null) new GameObject("NetRoot").AddComponent<NetRoot>();
    }

    /// Кнопка главного меню «Игра по Wi-Fi»
    public static void OpenLobby() => SceneManager.LoadScene(LobbyScene);

    /// Выход из сессии (кнопка «В меню» в матче)
    public static void LeaveSession()
    {
        if (Instance != null) Instance.Leave();
    }

    /// Отправка хосту (только для клиента)
    public static void SendToHost(string type, object payload)
    {
        if (Instance != null && Instance.Client != null) Instance.Client.Send(type, payload);
    }

    public static void SendCmd(string kind, int value) => SendToHost("cmd", new CmdMsg { kind = kind, value = value });

    public static void SendShot(Ray r, bool aim) => SendToHost("shot", new ShotMsg
    {
        ox = r.origin.x, oy = r.origin.y, oz = r.origin.z,
        dx = r.direction.x, dy = r.direction.y, dz = r.direction.z, aim = aim,
    });

    private void Awake()
    {
        if (Instance != null) { Destroy(gameObject); return; }
        Instance = this;
        DontDestroyOnLoad(gameObject);
        Discovery = gameObject.AddComponent<LanDiscovery>();
    }

    private void OnDestroy()
    {
        if (Instance == this) Instance = null;
    }

    public bool StartHosting(string playerName)
    {
        Leave();
        Host = gameObject.AddComponent<LanHost>();
        if (Host.Open(playerName, MatchScene)) return true;
        Leave();
        return false;
    }

    public void Join(string address, string playerName)
    {
        Leave();
        Client = gameObject.AddComponent<LanClient>();
        Client.Disconnected += OnClientDisconnected;
        Client.Connect(address, playerName);
    }

    /// Хост запускает матч: участники получают «start» и загружают ту же сцену
    public bool StartMatch(int botCount)
    {
        if (Host == null) return false;
        string[] names = Host.StartMatch(botCount, out int bots);
        if (names == null) return false;
        NetSession.Begin(true, 0, names, bots, MatchScene);
        SceneManager.LoadScene(MatchScene);
        return true;
    }

    /// Выход из сессии: закрыть хост или клиента и сбросить состояние матча
    public void Leave()
    {
        if (Host != null) { Host.Close(); Destroy(Host); Host = null; }
        if (Client != null) { Client.Close(); Destroy(Client); Client = null; }
        NetSession.Reset();
    }

    /// Связь с хостом потеряна. В матче возвращаемся в лобби с сообщением; в лобби ошибку покажет LanLobby.
    private void OnClientDisconnected(string reason)
    {
        if (SceneManager.GetActiveScene().name != MatchScene) return;
        LastError = reason ?? "";
        Leave();
        SceneManager.LoadScene(LobbyScene);
    }
}
