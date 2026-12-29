using UnityEngine;

/// Безопасная зона: круг, который сужается по фазам. Вне круга здоровье убывает.
public class SafeZone : MonoBehaviour
{
    [System.Serializable]
    public class Phase
    {
        public float waitSeconds = 120f;     // сколько зона стоит на месте
        public float shrinkSeconds = 60f;    // сколько сужается
        [Range(0.05f, 1f)] public float radiusFraction = 0.55f;   // новый радиус = текущий × fraction
        public float damagePerSecond = 1f;   // урон вне зоны
    }

    public static SafeZone Instance { get; private set; }

    [SerializeField] private Phase[] phases =
    {
        new Phase { waitSeconds = 120f, shrinkSeconds = 60f, radiusFraction = 0.55f, damagePerSecond = 1f },
        new Phase { waitSeconds = 90f,  shrinkSeconds = 50f, radiusFraction = 0.5f,  damagePerSecond = 2f },
        new Phase { waitSeconds = 60f,  shrinkSeconds = 40f, radiusFraction = 0.45f, damagePerSecond = 4f },
        new Phase { waitSeconds = 45f,  shrinkSeconds = 30f, radiusFraction = 0.4f,  damagePerSecond = 8f },
        new Phase { waitSeconds = 30f,  shrinkSeconds = 25f, radiusFraction = 0.3f,  damagePerSecond = 12f },
    };
    [SerializeField] private int ringSegments = 72;

    public Vector3 Center { get; private set; }
    public float Radius { get; private set; }
    /// Круг, до которого зона сузится в следующий раз: его показывает карта
    public Vector3 NextCenter { get; private set; }
    public float NextRadius { get; private set; }
    public int PhaseNumber => Remote ? netPhase : phaseIndex + 1;
    public float TimeLeft => Remote ? netTimeLeft : shrinking
        ? Mathf.Max(0f, Current.shrinkSeconds - timer)
        : Mathf.Max(0f, Current.waitSeconds - timer);

    private Phase Current => phases[Mathf.Min(phaseIndex, phases.Length - 1)];
    private int phaseIndex;
    private float timer;
    private bool shrinking;
    private bool running;
    private float fromRadius;
    private float toRadius;
    private Vector3 fromCenter;
    private Vector3 toCenter;
    private LineRenderer ring;
    public bool Remote;             // клиент по Wi-Fi: круг приходит с хоста, сам не сужается и не наносит урон
    private int netPhase = 1;
    private float netTimeLeft;

    private void Awake()
    {
        Instance = this;
        ring = gameObject.AddComponent<LineRenderer>();
        ring.loop = true;
        ring.useWorldSpace = true;
        ring.positionCount = ringSegments;
        ring.startWidth = 1.2f;
        ring.endWidth = 1.2f;
        ring.startColor = new Color(0.3f, 0.8f, 1f, 0.9f);
        ring.endColor = ring.startColor;
        Shader sh = Shader.Find("Sprites/Default");
        if (sh != null) ring.material = new Material(sh);
    }

    private void OnDestroy()
    {
        if (Instance == this) Instance = null;
    }

    public void Begin(Vector3 center, float radius)
    {
        Center = center;
        Radius = radius;
        phaseIndex = 0;
        timer = 0f;
        shrinking = false;
        running = true;
        PickNext();
        DrawRing();
    }

    /// Клиент по Wi-Fi: круг, фаза и время до сужения приходят с хоста
    public void ApplyNet(Vector3 center, float radius, int phase, float timeLeft, Vector3 nextCenter, float nextRadius)
    {
        NextCenter = nextCenter;
        NextRadius = nextRadius;
        Center = center;
        Radius = radius;
        netPhase = phase;
        netTimeLeft = timeLeft;
        DrawRing();
    }

    public bool Contains(Vector3 point)
    {
        float dx = point.x - Center.x;
        float dz = point.z - Center.z;
        return dx * dx + dz * dz <= Radius * Radius;
    }

    private void Update()
    {
        if (Remote) { DrawRing(); return; }
        if (!running) return;
        if (DevMode.ZoneFrozen) { DrawRing(); return; }
        float dt = Time.deltaTime;
        Phase p = Current;
        timer += dt;

        if (!shrinking)
        {
            if (timer >= p.waitSeconds) BeginShrink();
        }
        else
        {
            float t = Mathf.Clamp01(timer / p.shrinkSeconds);
            Radius = Mathf.Lerp(fromRadius, toRadius, t);
            Center = Vector3.Lerp(fromCenter, toCenter, t);
            if (t >= 1f)
            {
                shrinking = false;
                timer = 0f;
                phaseIndex = Mathf.Min(phaseIndex + 1, phases.Length - 1);
                PickNext();
            }
        }

        MatchManager match = MatchManager.Instance;
        if (match != null && !match.Finished)
        {
            float dps = Current.damagePerSecond;
            foreach (Health h in match.Entities)
            {
                if (!h.IsDead && !Contains(h.transform.position))
                    h.TakeDamage(dps * dt, BodyPart.Zone, null);
            }
        }

        DrawRing();
    }

    /// Режим разработчика: не ждать таймера
    public void ShrinkNow()
    {
        if (!Remote && running && !shrinking) BeginShrink();
    }

    private void BeginShrink()
    {
        shrinking = true;
        timer = 0f;
        fromRadius = Radius;
        toRadius = NextRadius;
        fromCenter = Center;
        toCenter = NextCenter;
    }

    /// Новый круг известен заранее и целиком лежит внутри старого
    private void PickNext()
    {
        NextRadius = Radius * Current.radiusFraction;
        Vector2 r = Random.insideUnitCircle * Mathf.Max(0f, Radius - NextRadius);
        NextCenter = Center + new Vector3(r.x, 0f, r.y);
    }

    private void DrawRing()
    {
        if (ring == null) return;
        for (int i = 0; i < ringSegments; i++)
        {
            float a = i / (float)ringSegments * Mathf.PI * 2f;
            ring.SetPosition(i, new Vector3(Center.x + Mathf.Cos(a) * Radius, 1f, Center.z + Mathf.Sin(a) * Radius));
        }
    }
}
