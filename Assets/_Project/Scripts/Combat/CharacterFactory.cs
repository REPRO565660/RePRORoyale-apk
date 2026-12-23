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

/// Собирает персонажа кодом: здоровье, оружие, управление, зоны попаданий и модель бойца (SoldierModel).
public static class CharacterFactory
{
    public static GameObject Create(string name, string theme, CharacterRole role, Vector3 position, Quaternion rotation)
    {
        var root = new GameObject(name);
        root.transform.SetPositionAndRotation(position, rotation);

        // Порядок важен: Awake компонентов читают друг друга (Health раньше Inventory)
        Health health = root.AddComponent<Health>();
        health.IsHuman = role == CharacterRole.Player || role == CharacterRole.NetHuman;

        if (role == CharacterRole.Visual)
        {
            root.AddComponent<RemoteVisual>();
            AddBody(root, health, theme);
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

        AddBody(root, health, theme);

        // Клиент по Wi-Fi: инвентарь ведёт хост, стартового набора здесь нет
        bool mirror = role == CharacterRole.Player && NetSession.Active && !NetSession.IsHost;
        inventory.Mirror = mirror;
        if (!mirror) inventory.GiveStartingLoadout();
        return root;
    }

    private static void AddBody(GameObject root, Health health, string theme)
    {
        // Зоны попаданий невидимы: форму бойца показывает модель
        AddPart(root, health, "Голова", BodyPart.Head, new Vector3(0f, 1.66f, 0.04f), 0.15f, 0f);
        AddPart(root, health, "Корпус", BodyPart.Chest, new Vector3(0f, 1.18f, 0f), 0.27f, 0.75f);
        AddPart(root, health, "Ноги", BodyPart.Limb, new Vector3(0f, 0.44f, 0f), 0.22f, 0.88f);
        SoldierModel model = SoldierModel.Attach(root, health, theme);
        // Голова и корпус ходят вместе с костями: присед и наклон честно меняют зоны попаданий
        root.transform.Find("Голова").SetParent(model.Bone("Head"), true);
        root.transform.Find("Корпус").SetParent(model.Bone("Chest"), true);
    }

    private static void AddPart(GameObject root, Health health, string partName, BodyPart part, Vector3 localPos, float radius, float height)
    {
        var go = new GameObject(partName);
        go.transform.SetParent(root.transform, false);
        go.transform.localPosition = localPos;

        // Триггер: не толкает CharacterController, но луч его видит
        if (height <= 0f)
        {
            SphereCollider c = go.AddComponent<SphereCollider>();
            c.radius = radius;
            c.isTrigger = true;
        }
        else
        {
            CapsuleCollider c = go.AddComponent<CapsuleCollider>();
            c.radius = radius;
            c.height = height;
            c.isTrigger = true;
        }
        Hitbox box = go.AddComponent<Hitbox>();
        box.Part = part;
        box.Owner = health;
    }
}
