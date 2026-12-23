// Листва и трава: вырез по альфе, свет сквозь лист, качание на ветру (сила в альфе цвета вершин).
Shader "Repro/Foliage"
{
    Properties
    {
        _Color ("Цвет", Color) = (1,1,1,1)
        _MainTex ("Картинка", 2D) = "white" {}
        _Cutoff ("Порог", Range(0,1)) = 0.38
        _Wind ("Ветер", Float) = 0.12
        _FadeStart ("Начало исчезания", Float) = 1000
        _FadeEnd ("Конец исчезания", Float) = 1200
    }
    SubShader
    {
        Tags { "RenderType"="TransparentCutout" "Queue"="AlphaTest" }
        Cull Off
        AlphaToMask On
        CGPROGRAM
        #pragma surface surf Leaf vertex:vert addshadow noforwardadd nolightmap nodynlightmap nodirlightmap nometa exclude_path:deferred exclude_path:prepass
        #pragma target 3.0
        sampler2D _MainTex;
        fixed4 _Color;
        half _Cutoff, _Wind;
        float _FadeStart, _FadeEnd;
        struct Input { float2 uv_MainTex; fixed4 color : COLOR; };

        void vert (inout appdata_full v)
        {
            float3 w = mul(unity_ObjectToWorld, v.vertex).xyz;
            float t = _Time.y;
            float3 s;
            s.x = sin(t * 1.3 + w.x * 0.35 + w.z * 0.2) + 0.45 * sin(t * 3.7 + w.x * 1.7);
            s.z = cos(t * 1.1 + w.z * 0.30) + 0.45 * sin(t * 4.1 + w.z * 1.9);
            s.y = 0.25 * sin(t * 2.9 + w.x + w.z);
            w += s * v.color.a * _Wind;
            // Дальняя трава уходит в землю, а не пропадает рывком
            float d = distance(w.xz, _WorldSpaceCameraPos.xz);
            w.y -= saturate((d - _FadeStart) / max(0.01, _FadeEnd - _FadeStart)) * 0.6 * step(_FadeStart, 900);
            v.vertex = mul(unity_WorldToObject, float4(w, 1));
        }

        half4 LightingLeaf (SurfaceOutput s, half3 lightDir, half3 viewDir, half atten)
        {
            half nl = dot(s.Normal, lightDir);
            half wrap = saturate(nl * 0.6 + 0.4);
            half through = pow(saturate(dot(viewDir, -lightDir)), 3) * 0.75 + saturate(-nl) * 0.25;
            half4 c;
            c.rgb = s.Albedo * _LightColor0.rgb * atten * (wrap * 0.85 + through * half3(1.0, 1.05, 0.45));
            c.a = s.Alpha;
            return c;
        }

        void surf (Input IN, inout SurfaceOutput o)
        {
            fixed4 c = tex2D(_MainTex, IN.uv_MainTex);
            half a = (c.a - _Cutoff) / max(fwidth(c.a), 0.0001) + 0.5;
            clip(a - 0.02);
            o.Albedo = c.rgb * _Color.rgb * IN.color.rgb * 1.275;
            o.Alpha = saturate(a);
        }
        ENDCG
    }
    FallBack "Transparent/Cutout/VertexLit"
}
