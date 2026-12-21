using UnityEngine;
using UnityEngine.AI;

/// Роль персонажа при сборке.
public enum CharacterRole
{
    Player,    // игрок на этом телефоне (одиночный матч, хост или клиент по Wi-Fi)
    Bot,       // бот, решает BotAI (одиночный матч и хост)
    NetHuman,  // живой игрок по Wi-Fi на хосте: положение с телефона, решения принимает хост
    Visual,    // персонаж на клиенте: только показ, положение приходит с хоста
}

/// Собирает персонажа кодом из примитивов. Поэтому прототипу не нужны префабы.
public static class CharacterFactory
{
    public static GameObject Create(string name, Color color, CharacterRole role, Vector3 position, Quaternion rotation)
    {
        var root = new GameObject(name);
        root.transform.SetPositionAndRotation(position, rotation);

        // Порядок важен: Awake компонентов читают друг друга (Health раньше Inventory)
        Health health = root.AddComponent<Health>();
        health.IsHuman = role == CharacterRole.Player || role == CharacterRole.NetHuman;

        if (role == CharacterRole.Visual)
        {
            root.AddComponent<RemoteVisual>();
            AddBody(root, health, color);
            return root;
        }

        Inventory inventory = root.AddComponent<Inventory>();
        root.AddComponent<Weapon>();

        switch (role)
        {
            case CharacterRole.Player:
            {
                CharacterController cc = root.AddComponent<CharacterController>();
                cc.height = 1.8f;
                cc.radius = 0.35f;
                cc.center = new Vector3(0f, 0.9f, 0f);
                root.AddComponent<ThirdPersonController>();
                root.AddComponent<PlayerShooter>();
                break;
            }
            case CharacterRole.NetHuman:
                root.AddComponent<NetAvatar>();
                break;
            default:   // Bot
            {
                NavMeshAgent agent = root.AddComponent<NavMeshAgent>();
                agent.radius = 0.35f;
                agent.height = 1.8f;
                agent.speed = 3.5f;
                agent.acceleration = 12f;
                agent.angularSpeed = 360f;
                agent.stoppingDistance = 0.5f;
                root.AddComponent<BotAI>();
                break;
            }
        }

        AddBody(root, health, color);

        // Клиент по Wi-Fi: инвентарь ведёт хост, стартового набора здесь нет
        bool mirror = role == CharacterRole.Player && NetSession.Active && !NetSession.IsHost;
        inventory.Mirror = mirror;
        if (!mirror) inventory.GiveStartingLoadout();
        return root;
    }

    /// Окраска объекта (URP Lit использует _BaseColor)
    public static void Paint(GameObject go, Color color)
    {
        Renderer r = go.GetComponent<Renderer>();
        if (r == null) return;
        Material m = r.material;
        m.color = color;
        if (m.HasProperty("_BaseColor")) m.SetColor("_BaseColor", color);
    }

    private static void AddBody(GameObject root, Health health, Color color)
    {
        AddPart(root, health, "Голова", BodyPart.Head, PrimitiveType.Sphere,
            new Vector3(0f, 1.62f, 0f), new Vector3(0.3f, 0.3f, 0.3f), color);
        AddPart(root, health, "Корпус", BodyPart.Chest, PrimitiveType.Capsule,
            new Vector3(0f, 1.05f, 0f), new Vector3(0.55f, 0.45f, 0.55f), color);
        AddPart(root, health, "Ноги", BodyPart.Limb, PrimitiveType.Capsule,
            new Vector3(0f, 0.4f, 0f), new Vector3(0.35f, 0.35f, 0.35f), color * 0.7f);
        AddGun(root);
    }

    private static void AddPart(GameObject root, Health health, string partName, BodyPart part,
        PrimitiveType type, Vector3 localPos, Vector3 localScale, Color color)
    {
        GameObject go = GameObject.CreatePrimitive(type);
        go.name = partName;
        go.transform.SetParent(root.transform, false);
        go.transform.localPosition = localPos;
        go.transform.localScale = localScale;
        Paint(go, color);

        // Триггер: не толкает CharacterController, но луч его видит
        go.GetComponent<Collider>().isTrigger = true;
        Hitbox box = go.AddComponent<Hitbox>();
        box.Part = part;
        box.Owner = health;
    }

    private static void AddGun(GameObject root)
    {
        GameObject gun = GameObject.CreatePrimitive(PrimitiveType.Cube);
        gun.name = "Оружие в руке";
        gun.transform.SetParent(root.transform, false);
        gun.transform.localPosition = new Vector3(0.25f, 1.25f, 0.35f);
        gun.transform.localScale = new Vector3(0.1f, 0.12f, 0.3f);
        gun.GetComponent<Collider>().enabled = false;
        Paint(gun, new Color(0.15f, 0.15f, 0.15f));
    }
}
