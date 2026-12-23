// Основной материал: бойцы, оружие, здания, камни. Цвет × цвет вершин, рельеф, гладкость.
Shader "Repro/Lit"
{
    Properties
    {
        _Color ("Цвет", Color) = (1,1,1,1)
        _MainTex ("Картинка", 2D) = "white" {}
        [Normal] _BumpMap ("Рельеф", 2D) = "bump" {}
        _Bump ("Сила рельефа", Float) = 1
        _Smooth ("Гладкость", Float) = 0.2
        _Metal ("Металл", Float) = 0
        _AlphaSmooth ("Гладкость из альфы", Float) = 0
    }
    SubShader
    {
        Tags { "RenderType"="Opaque" }
        LOD 200
        CGPROGRAM
        #pragma surface surf Standard fullforwardshadows noforwardadd nolightmap nodynlightmap nodirlightmap nometa exclude_path:deferred exclude_path:prepass
        #pragma target 3.0
        sampler2D _MainTex, _BumpMap;
        fixed4 _Color;
        half _Bump, _Smooth, _Metal, _AlphaSmooth;
        struct Input { float2 uv_MainTex; fixed4 color : COLOR; };

        void surf (Input IN, inout SurfaceOutputStandard o)
        {
            fixed4 c = tex2D(_MainTex, IN.uv_MainTex);
            o.Albedo = c.rgb * _Color.rgb * IN.color.rgb * 1.275;
            half3 n = UnpackNormal(tex2D(_BumpMap, IN.uv_MainTex));
            n.xy *= _Bump;
            o.Normal = normalize(n);
            o.Smoothness = _Smooth * lerp(1, c.a, _AlphaSmooth);
            o.Metallic = _Metal * lerp(1, smoothstep(0.5, 0.62, c.a), _AlphaSmooth);
        }
        ENDCG
    }
    FallBack "Diffuse"
}
