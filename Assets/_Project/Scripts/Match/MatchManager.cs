using System.Collections.Generic;
using UnityEngine;

/// Матч: люди и боты на острове, победа — «остался последним».
/// Три режима: одиночный (игрок и боты), хост по Wi-Fi (хост считает матч), клиент по Wi-Fi (только показывает).
public class MatchManager : MonoBehaviour
{
    public static MatchManager Instance { get; private set; }

    [SerializeField] private IslandBuilder island;
    [SerializeField] private SafeZone zone;
    [SerializeField] private ThirdPersonCamera cam;
    [SerializeField] private int botCount = 25;     // одиночный матч: по ТЗ 20–30 ботов

    private static readonly Color HumanColor = new Color(0.2f, 0.6f, 1f);
    private static readonly Color RemoteHumanColor = new Color(0.4f, 0.8f, 0.5f);
    private static readonly Color BotColor = new Color(0.9f, 0.35f, 0.3f);

    public ThirdPersonController Player { get; private set; }
    public readonly List<Health> Entities = new List<Health>();
    public bool Finished { get; private set; }
    public bool Spawned { get; private set; }
    public int TotalPlayers => Entities.Count;
    public int Kills => Player != null ? Player.Health.Kills : 0;

    public int AliveCount
    {
        get
        {
            int n = 0;
            foreach (Health h in Entities)
                if (!h.IsDead) n++;
            return n;
        }
    }

    /// (победа, место) — для игрока на этом телефоне
    public event System.Action<bool, int> Ended;

    private static bool Networked => NetSession.Active;
    private static bool IsClient => NetSession.Active && !NetSession.IsHost;

    private NetMatch net;
    private bool awaitingInit;
    private bool resultShown;

    private void Awake()
    {
        Instance = this;
    }

    private void OnDestroy()
    {
        if (Instance == this) Instance = null;
    }

    private void Start()
    {
        if (cam == null) cam = FindObjectOfType<ThirdPersonCamera>();
        if (LootManager.Instance == null) gameObject.AddComponent<LootManager>();
        if (Networked) net = gameObject.AddComponent<NetMatch>();

        zone.Remote = IsClient;
        island.Build();
        zone.Begin(island.Center, island.Radius);

        if (IsClient)
        {
            awaitingInit = true;    // точки спавна и лут придут с хоста
            return;
        }

        LootManager.Instance.SpawnInitial(island);
        SpawnHostOrSolo();
        Spawned = true;
        if (net != null) net.BeginHost(island.SpawnPoints.GetRange(0, TotalPlayers).ToArray());
    }

    private void Update()
    {
        if (awaitingInit && NetSession.Init != null)
        {
            awaitingInit = false;
            SpawnClientWorld(NetSession.Init);
        }

        // Клиент по Wi-Fi: итог приходит с хоста в снимке своего состояния
        if (IsClient && !resultShown && Player != null && Player.Health.Place > 0)
        {
            resultShown = true;
            Ended?.Invoke(Player.Health.Won, Player.Health.Place);
        }
    }

    /// Хост и одиночный матч: создаёт всех участников
    private void SpawnHostOrSolo()
    {
        List<Vector3> spawns = island.SpawnPoints;
        int humans = Networked ? NetSession.Names.Length : 1;
        int bots = Networked ? NetSession.BotCount : botCount;
        int total = Mathf.Min(humans + bots, spawns.Count);
        if (total < humans + bots) Debug.LogWarning("Точек спавна меньше, чем участников матча");

        for (int i = 0; i < total; i++)
        {
            Quaternion rot = Quaternion.Euler(0f, Random.Range(0f, 360f), 0f);
            GameObject go;
            if (i == 0)
            {
                string playerName = Networked ? NetSession.Names[0] : "Игрок";
                go = CharacterFactory.Create(playerName, HumanColor, CharacterRole.Player, spawns[i], rot);
                BindPlayer(go);
            }
            else if (i < humans)
            {
                go = CharacterFactory.Create(NetSession.Names[i], RemoteHumanColor, CharacterRole.NetHuman, spawns[i], rot);
            }
            else
            {
                go = CharacterFactory.Create("Бот " + i.ToString("00"), BotColor, CharacterRole.Bot, spawns[i], rot);
            }
            Register(go.GetComponent<Health>());
        }
    }

    /// Клиент по Wi-Fi: создаёт персонажей и лут по данным хоста
    private void SpawnClientWorld(InitMsg init)
    {
        int humans = NetSession.Names.Length;
        int total = Mathf.Min(humans + NetSession.BotCount, init.spawns.Length);

        for (int i = 0; i < total; i++)
        {
            GameObject go;
            if (i == NetSession.You)
            {
                go = CharacterFactory.Create(NetSession.Names[i], HumanColor, CharacterRole.Player, init.spawns[i], Quaternion.identity);
                BindPlayer(go);
            }
            else if (i < humans)
            {
                go = CharacterFactory.Create(NetSession.Names[i], RemoteHumanColor, CharacterRole.Visual, init.spawns[i], Quaternion.identity);
            }
            else
            {
                go = CharacterFactory.Create("Бот " + i.ToString("00"), BotColor, CharacterRole.Visual, init.spawns[i], Quaternion.identity);
            }
            Entities.Add(go.GetComponent<Health>());
        }

        if (init.loot != null)
            foreach (LootEntry e in init.loot) LootManager.Instance.SpawnNet(e);

        Spawned = true;
    }

    private void BindPlayer(GameObject playerGo)
    {
        Player = playerGo.GetComponent<ThirdPersonController>();
        cam.Target = playerGo.transform;
        cam.Controller = Player;
        playerGo.GetComponent<PlayerShooter>().ShotCamera = cam.Cam;
        TouchInput.Instance.Player = Player;
    }

    private void Register(Health h)
    {
        Entities.Add(h);
        h.Died += OnEntityDied;
    }

    /// Вызывается сетевым слоем клиента, когда хост сообщил, что матч закончен
    public void SetFinished(bool value)
    {
        Finished = value;
    }

    private void OnEntityDied(Health dead)
    {
        if (Finished) return;

        if (dead.LastAttacker != null && dead.LastAttacker != dead)
            dead.LastAttacker.Kills++;

        if (dead.IsHuman) dead.Place = AliveCount + 1;
        if (dead == Player.Health) Ended?.Invoke(false, dead.Place);

        // Выбывший участник уходит с карты; игрок на этом телефоне остаётся и видит итоги
        if (dead != Player.Health) dead.gameObject.SetActive(false);

        if (AliveCount == 1)
        {
            foreach (Health h in Entities)
            {
                if (h.IsDead) continue;
                if (h.IsHuman)
                {
                    h.Place = 1;
                    h.Won = true;
                    if (h == Player.Health) Ended?.Invoke(true, 1);
                }
                break;
            }
            Finished = true;
        }
        else if (!AnyHumanAlive())
        {
            Finished = true;
        }
    }

    private bool AnyHumanAlive()
    {
        foreach (Health h in Entities)
            if (h.IsHuman && !h.IsDead) return true;
        return false;
    }
}
