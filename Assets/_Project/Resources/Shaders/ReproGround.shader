// Земля: трава и грунт смешиваются по цвету вершин и шуму, на склонах камень. Координаты из мира.
Shader "Repro/Ground"
{
    Properties
    {
        _Grass ("Трава", 2D) = "white" {}
        [Normal] _GrassN ("Трава: рельеф", 2D) = "bump" {}
        _Dirt ("Грунт", 2D) = "white" {}
        [Normal] _DirtN ("Грунт: рельеф", 2D) = "bump" {}
        _Rock ("Камень", 2D) = "white" {}
        _Road ("Дороги", 2D) = "black" {}
        _Size ("Размер острова", Float) = 1000
    }
    SubShader
    {
        Tags { "RenderType"="Opaque" }
        CGPROGRAM
        #pragma surface surf Standard fullforwardshadows noforwardadd nolightmap nodynlightmap nodirlightmap nometa exclude_path:deferred exclude_path:prepass
        #pragma target 3.0
        sampler2D _Grass, _GrassN, _Dirt, _DirtN, _Rock, _Road;
        float _Size;
        struct Input { float3 worldPos; fixed4 color : COLOR; };

        void surf (Input IN, inout SurfaceOutputStandard o)
        {
            float2 p = IN.worldPos.xz;
            float2 uv = p * 0.28;
            half big = tex2D(_Dirt, p * 0.0113).g;
            half mid = tex2D(_Grass, p * 0.047 + 0.37).g;
            fixed3 g = tex2D(_Grass, uv).rgb * (0.70 + 1.6 * mid);
            g = lerp(g, g * half3(1.35, 1.12, 0.72), saturate((big - 0.36) * 5));
            fixed4 d = tex2D(_Dirt, uv * 0.8);
            half k = saturate((IN.color.r * 1.9 - 0.45 + (big - 0.40) * 1.5) * 2.2 + (d.r - 0.42) * 1.2);
            fixed3 c = lerp(g, d.rgb * (0.85 + 0.5 * mid), k);
            // Дорога: светлый укатанный гравий, край рваный
            half road = tex2D(_Road, p / _Size + 0.5).r * step(max(abs(p.x), abs(p.y)), _Size * 0.5);
            fixed4 gr = tex2D(_Dirt, uv * 1.7 + 0.31);
            half rk = saturate((road - 0.42 + (d.r - 0.42) * 1.1 + (mid - 0.26) * 0.9) * 3.5);
            c = lerp(c, lerp(d.rgb, gr.rgb, 0.5) * half3(1.00, 0.98, 0.98) * (0.80 + 0.55 * mid + 0.25 * road), rk);
            k = max(k, rk);
            fixed3 r = tex2D(_Rock, IN.worldPos.xy * 0.03 + IN.worldPos.zz * 0.02).rgb;
            c = lerp(c, r * 0.8, IN.color.g);
            o.Albedo = c;
            half3 n = lerp(UnpackNormal(tex2D(_GrassN, uv)), UnpackNormal(tex2D(_DirtN, uv * 0.8)), k);
            n.xy *= 1 - IN.color.g;
            o.Normal = normalize(n);
            o.Smoothness = 0.08 + k * 0.08;
        }
        ENDCG
    }
    FallBack "Diffuse"
}
