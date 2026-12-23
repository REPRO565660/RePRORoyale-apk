using UnityEngine;

/// Звуки игры: запас источников, чтобы стрельба не создавала объекты на ходу.
/// Музыка и шум природы звучат отдельно; громкость музыки и звуков задаёт игрок.
public class Sfx : MonoBehaviour
{
    private static Sfx instance;
    private AudioSource[] world;
    private AudioSource ui, ambient;
    private readonly AudioSource[] music = new AudioSource[2];      // новая мелодия плавно сменяет старую
    private readonly float[] level = new float[2];                  // 0…1, плавность
    private readonly float[] loud = new float[2];
    private int playing;
    private float fade = 1f;
    private float ambientLoud;
    private int next;

    private static Sfx Get()
    {
        if (instance != null) return instance;
        if (!Application.isPlaying) return null;
        instance = new GameObject("Звук").AddComponent<Sfx>();
        instance.world = new AudioSource[24];
        for (int i = 0; i < instance.world.Length; i++)
        {
            var go = new GameObject("Источник");
            go.transform.SetParent(instance.transform, false);
            AudioSource a = go.AddComponent<AudioSource>();
            a.playOnAwake = false;
            a.spatialBlend = 1f;
            a.dopplerLevel = 0f;
            a.rolloffMode = AudioRolloffMode.Linear;
            a.minDistance = 2f;
            instance.world[i] = a;
        }
        instance.ui = instance.Flat();
        instance.ambient = instance.Flat();
        for (int i = 0; i < 2; i++)
        {
            instance.music[i] = instance.Flat();
            instance.music[i].priority = 0;      // выстрелы не должны обрывать музыку
        }
        return instance;
    }

    private AudioSource Flat()
    {
        AudioSource a = gameObject.AddComponent<AudioSource>();
        a.playOnAwake = false;
        a.volume = 0f;
        return a;
    }

    private void Awake() => volume = GameSettings.Sound;

    private float volume = 1f;

    /// Звук в точке мира, слышен до range метров
    public static void At(string name, Vector3 position, float volume, float range, float pitch = 0f)
    {
        Sfx s = Get();
        if (s == null || s.volume <= 0f) return;
        Camera cam = Camera.main;
        if (cam != null && (cam.transform.position - position).sqrMagnitude > range * range) return;
        AudioClip c = ArtLib.Sound(name);
        if (c == null) return;
        AudioSource a = s.world[s.next];
        s.next = (s.next + 1) % s.world.Length;
        a.transform.position = position;
        a.clip = c;
        a.volume = volume * s.volume;
        a.maxDistance = range;
        a.pitch = pitch > 0f ? pitch : Random.Range(0.94f, 1.06f);
        a.Play();
    }

    /// Звук интерфейса и своего оружия: без направления
    public static void Ui(string name, float volume)
    {
        Sfx s = Get();
        AudioClip c = s != null ? ArtLib.Sound(name) : null;
        if (c == null) return;
        s.ui.volume = 1f;
        s.ui.PlayOneShot(c, volume * s.volume);
    }

    /// Шум места: дождь, ветер
    public static void Ambient(string name, float volume)
    {
        Sfx s = Get();
        AudioClip c = s != null ? ArtLib.Sound(name) : null;
        if (c == null) return;
        s.ambientLoud = volume;
        s.ambient.clip = c;
        s.ambient.loop = true;
        s.ambient.volume = volume * s.volume;
        s.ambient.Play();
    }

    /// Музыка: прежняя затихает, новая нарастает за seconds
    public static void Music(string name, float volume, bool loop, float seconds = 0.6f)
    {
        Sfx s = Get();
        AudioClip c = s != null ? ArtLib.Sound(name) : null;
        if (c == null) return;
        s.playing = 1 - s.playing;
        int i = s.playing;
        s.fade = Mathf.Max(0.05f, seconds);
        s.level[i] = loop ? 0f : 1f;             // удар в начале заставки нельзя смазать нарастанием
        s.loud[i] = volume;
        s.music[i].clip = c;
        s.music[i].loop = loop;
        s.music[i].volume = s.level[i] * volume * GameSettings.Music;
        s.music[i].Play();
    }

    /// Громкость поменяли в настройках
    public static void ApplyVolumes()
    {
        if (instance == null) return;
        instance.volume = GameSettings.Sound;
        instance.ambient.volume = instance.ambientLoud * instance.volume;
        instance.Mix(GameSettings.Music);
    }

    private void Update()
    {
        float step = Time.unscaledDeltaTime / fade;
        bool moving = false;
        for (int i = 0; i < 2; i++)
        {
            float want = i == playing ? 1f : 0f;
            if (Mathf.Approximately(level[i], want)) continue;
            level[i] = Mathf.MoveTowards(level[i], want, step);
            moving = true;
            if (level[i] <= 0f) music[i].Stop();
        }
        if (moving) Mix(GameSettings.Music);
    }

    private void Mix(float master)
    {
        for (int i = 0; i < 2; i++) music[i].volume = level[i] * loud[i] * master;
    }
}
