using UnityEditor;
using UnityEngine;

/// Музыка хранится сжатой и распаковывается на ходу: целиком в памяти она занимала бы десятки мегабайт
public class AudioImport : AssetPostprocessor
{
    private void OnPreprocessAudio()
    {
        if (!assetPath.Contains("/Audio/music_")) return;
        var importer = (AudioImporter)assetImporter;
        AudioImporterSampleSettings s = importer.defaultSampleSettings;
        s.loadType = AudioClipLoadType.CompressedInMemory;
        s.compressionFormat = AudioCompressionFormat.Vorbis;
        s.quality = 0.75f;
        importer.defaultSampleSettings = s;
    }
}
