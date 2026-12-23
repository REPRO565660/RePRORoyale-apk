using UnityEngine;

/// Звуки игры: запас источников, чтобы стрельба не создавала объекты на ходу.
public class Sfx : MonoBehaviour
{
    private static Sfx instance;
    private AudioSource[] world;
    private AudioSource ui;
    private AudioSource music;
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
        instance.ui = instance.gameObject.AddComponent<AudioSource>();
        instance.ui.playOnAwake = false;
        instance.music = instance.gameObject.AddComponent<AudioSource>();
        instance.music.playOnAwake = false;
        return instance;
    }

    /// Звук в точке мира, слышен до range метров
    public static void At(string name, Vector3 position, float volume, float range, float pitch = 0f)
    {
        Sfx s = Get();
        if (s == null) return;
        Camera cam = Camera.main;
        if (cam != null && (cam.transform.position - position).sqrMagnitude > range * range) return;
        AudioClip c = ArtLib.Sound(name);
        if (c == null) return;
        AudioSource a = s.world[s.next];
        s.next = (s.next + 1) % s.world.Length;
        a.transform.position = position;
        a.clip = c;
        a.volume = volume;
        a.maxDistance = range;
        a.pitch = pitch > 0f ? pitch : Random.Range(0.94f, 1.06f);
        a.Play();
    }

    /// Звук интерфейса и своего оружия: без направления
    public static void Ui(string name, float volume, float pitch = 1f)
    {
        Sfx s = Get();
        AudioClip c = s != null ? ArtLib.Sound(name) : null;
        if (c != null) s.ui.PlayOneShot(c, volume);
    }

    public static void Music(string name, float volume, bool loop)
    {
        Sfx s = Get();
        AudioClip c = s != null ? ArtLib.Sound(name) : null;
        if (c == null) return;
        s.music.clip = c;
        s.music.loop = loop;
        s.music.volume = volume;
        s.music.Play();
    }
}
