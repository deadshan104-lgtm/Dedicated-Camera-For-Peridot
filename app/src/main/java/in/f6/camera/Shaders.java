package in.f6.camera;

/** The preview samples horizontal slices and the video shader samples a 3D texture. */
final class Shaders {
    static final String VERTEX="#version 300 es\n"+
        "out highp vec2 uv;\nuniform vec4 box;\n"+
        "void main(){\n"+
        " vec2 t=vec2(float((gl_VertexID<<1)&2),float(gl_VertexID&2));\n"+
        " uv=box.xy+box.zw*vec2(t.x,1.0-t.y);\n"+
        " gl_Position=vec4(2.0*t-1.0,0.0,1.0);\n}\n";
    static final String FRAGMENT="#version 300 es\n"+
        "#extension GL_OES_EGL_image_external_essl3 : require\n"+
        "precision highp float;\nin highp vec2 uv;\nout vec4 frag;\n"+
        "uniform highp samplerExternalOES camera;\nuniform highp sampler3D lut;\nuniform float n;\n"+
        "void main(){\n"+
        " vec3 v=clamp(texture(camera,uv).rgb,0.0,1.0);\n"+
        " frag=vec4(texture(lut,(v*(n-1.0)+0.5)/n).rgb,1.0);\n}\n";
    static final String PREVIEW=
        "uniform shader scene;\nuniform shader table;\nuniform float n;\n"+
        "uniform float zebra;\nuniform float peak;\nuniform float stepPx;\n"+
        "float luma(float3 c){return dot(c,float3(0.2126,0.7152,0.0722));}\n"+
        "float gray(float2 p){return luma(float3(scene.eval(p).rgb));}\n"+
        "half4 main(float2 p){\n"+
        " float3 rgb=clamp(float3(scene.eval(p).rgb),0.0,1.0);\n"+
        " if(n>1.0){\n"+
        "  float3 q=rgb*(n-1.0);\n"+
        "  float z=floor(q.b);\n"+
        "  float2 a=float2(z*n+q.r+0.5,q.g+0.5);\n"+
        "  float2 b=float2(min(z+1.0,n-1.0)*n+q.r+0.5,q.g+0.5);\n"+
        "  rgb=mix(float3(table.eval(a).rgb),float3(table.eval(b).rgb),q.b-z);\n"+
        " }\n"+
        " if(peak>0.0){\n"+
        "  float2 h=float2(stepPx,0.0);\n"+
        "  float dx=gray(p+h)-gray(p-h);\n"+
        "  float dy=gray(p+h.yx)-gray(p-h.yx);\n"+
        "  if(dx*dx+dy*dy>0.043)rgb=float3(0.0,1.0,0.83);\n"+
        " }\n"+
        " if(zebra>0.0 && luma(rgb)>=zebra && fract((p.x+p.y)/(stepPx*10.0))<0.48)\n"+
        "  rgb=float3(0.12,0.10,0.09);\n"+
        " return half4(half3(rgb),1.0);\n}\n";
}
