using UnityEditor;
using UnityEngine;

/// Настройки импорта картинок и звуков из Resources/Art: рельеф, вырез по альфе, иконки, сжатие для телефона.
public class ArtImport : AssetPostprocessor
{
    private void OnPreprocessTexture()
    {
        string p = assetPath.Replace('\\', '/');
        var t = (TextureImporter)assetImporter;
        if (p.Contains("/_Project/Icon/") || p.Contains("/Resources/Art/Menu/"))
        {
            // Иконка и главный экран: без сжатия и уменьшенных копий, чтобы не терять чёткость
            string name = System.IO.Path.GetFileNameWithoutExtension(p);
            bool sprite = p.Contains("/Menu/") && !name.StartsWith("menu_");
            t.textureType = sprite ? TextureImporterType.Sprite : TextureImporterType.Default;
            if (sprite) t.spriteImportMode = SpriteImportMode.Single;
            t.sRGBTexture = name != "menu_mask";
            t.alphaIsTransparency = sprite || name == "icon_round" || name == "icon_front";
            t.mipmapEnabled = false;
            t.npotScale = TextureImporterNPOTScale.None;
            t.wrapMode = TextureWrapMode.Clamp;
            t.maxTextureSize = 2048;
            t.textureCompression = TextureImporterCompression.Uncompressed;
            if (name == "menu_bg")
                t.SetPlatformTextureSettings(new TextureImporterPlatformSettings
                {
                    name = "Android",
                    overridden = true,
                    maxTextureSize = 2048,
                    format = TextureImporterFormat.ASTC_4x4,
                });
            return;
        }
        if (!p.Contains("/Resources/Art/")) return;
        t.mipmapEnabled = true;

        if (p.Contains("/Ui/"))
        {
            t.textureType = TextureImporterType.Sprite;
            t.spriteImportMode = SpriteImportMode.Single;
            t.alphaIsTransparency = true;
            t.wrapMode = TextureWrapMode.Clamp;
            t.textureCompression = TextureImporterCompression.Uncompressed;
            return;
        }

        string file = System.IO.Path.GetFileNameWithoutExtension(p);
        t.anisoLevel = 4;
        if (file.EndsWith("_n"))
        {
            t.textureType = TextureImporterType.NormalMap;
            t.wrapMode = TextureWrapMode.Repeat;
        }
        else
        {
            t.textureType = TextureImporterType.Default;
            t.sRGBTexture = true;
            bool cut = file == "leaf_d" || file == "pine_d" || file == "blades_d";
            bool fx = file.StartsWith("fx_");
            // У листвы альфа — вырез: сохраняем её покрытие на дальних уменьшенных копиях
            t.alphaIsTransparency = cut || fx;
            t.mipMapsPreserveCoverage = cut;
            t.alphaTestReferenceValue = 0.38f;
            t.wrapMode = cut || fx ? TextureWrapMode.Clamp : TextureWrapMode.Repeat;
        }

        var android = new TextureImporterPlatformSettings
        {
            name = "Android",
            overridden = true,
            maxTextureSize = 1024,
            format = file.StartsWith("soldier") || file.StartsWith("weapons") ? TextureImporterFormat.ASTC_5x5 : TextureImporterFormat.ASTC_6x6,
        };
        t.SetPlatformTextureSettings(android);
    }

    private void OnPreprocessAudio()
    {
        if (!assetPath.Replace('\\', '/').Contains("/Resources/Art/Audio/")) return;
        var a = (AudioImporter)assetImporter;
        a.forceToMono = true;
        string file = System.IO.Path.GetFileNameWithoutExtension(assetPath);
        bool music = file == "intro" || file == "win" || file == "lose" || file == "wind" || file == "rain";
        a.defaultSampleSettings = new AudioImporterSampleSettings
        {
            loadType = music ? AudioClipLoadType.CompressedInMemory : AudioClipLoadType.DecompressOnLoad,
            compressionFormat = music ? AudioCompressionFormat.Vorbis : AudioCompressionFormat.ADPCM,
            quality = 0.7f,
            sampleRateSetting = AudioSampleRateSetting.PreserveSampleRate,
        };
    }
}
