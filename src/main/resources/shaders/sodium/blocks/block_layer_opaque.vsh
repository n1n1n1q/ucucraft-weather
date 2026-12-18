#version 330
#extension GL_ARB_separate_shader_objects : require

// UCUCraft Weather: Sodium 0.9.4's terrain shader for Minecraft 26.4, with grass, leaf and leaf-litter
// tints repainted for the season (see seasons.glsl). Based on Sodium by CaffeineMC, used under the
// PolyForm Shield License 1.0.0: https://polyformproject.org/licenses/shield/1.0.0

#include <sodium:globals.glsl>
#include <sodium:fog.glsl>
#include <sodium:chunk_vertex.glsl>
#include <ucucraft_weather:seasons.glsl>

layout(location = 0) out vec4 v_Color;
layout(location = 1) out vec2 v_TexCoord;
layout(location = 2) out vec2 v_FragDistance;
layout(location = 3) out float v_fadeFactor;
// Season: the vertex colour before the lightmap, the lightmap colour, the camera-relative position
// (the fragment shader finds the face from it), the season code and the darkening for each face shade.
// Locations 8 to 12: Sodium Extra adds its own fog varyings at 4 and 5, so the season varyings leave
// 4 to 7 free for it and stay under the 16 locations every driver offers.
layout(location = 8) out vec3 v_Tint;
layout(location = 9) out vec3 v_Light;
layout(location = 10) out vec3 v_Position;
layout(location = 11) flat out int v_Season;
layout(location = 12) out vec4 v_Darkening;

uniform isamplerBuffer u_SectionTimeInfo;

#ifdef VULKAN
layout(push_constant) uniform PC {
    vec3 u_RegionOffset;
    int u_CurrentTime;
    uint u_RegionID;
};
#else
uniform vec3 u_RegionOffset;
uniform int u_CurrentTime;
uniform uint u_RegionID;
#endif

#ifndef OIT_ALPHA_ONLY
uniform sampler2D u_LightTex; // The light map texture sampler
#endif

uvec3 _get_relative_chunk_coord(uint pos) {
    // Packing scheme is defined by LocalSectionIndex
    return uvec3(pos) >> uvec3(5u, 0u, 2u) & uvec3(7u, 3u, 7u);
}

vec3 _get_draw_translation(uint pos) {
    return _get_relative_chunk_coord(pos) * vec3(16.0);
}

void main() {
    _vert_init();

    // Transform the chunk-local vertex position into world model space
    vec3 translation = u_RegionOffset + _get_draw_translation(_draw_id);
    vec3 position = (_vert_position + translation) - u_CameraOffset;

    v_FragDistance = getFragDistance(position);

    int chunkId = int(_draw_id);
    int chunkFade = texelFetch(u_SectionTimeInfo, int((u_RegionID * 256u) + uint(chunkId))).r;
    float fade = clamp(float(u_CurrentTime - chunkFade) * u_FadePeriodInv, 0.0, 1.0);
    v_fadeFactor = (chunkFade < 0) ? 1.0 : fade;

    // Transform the vertex position into model-view-projection space
    gl_Position = u_ProjectionMatrix * u_ModelViewMatrix * vec4(position, 1.0);

    // Add the light color to the vertex color, and pass the texture coordinates to the fragment shader
#ifndef OIT_ALPHA_ONLY
    vec4 light = texture(u_LightTex, _vert_tex_light_coord);
    v_Color = _vert_color * light;
    v_Light = light.rgb;
    v_Season = season_code(u_LightTex);
#else
    v_Color = _vert_color;
    v_Light = vec3(1.0);
    v_Season = SEASON_NONE;
#endif
    v_Tint = _vert_color.rgb;
    v_Darkening = v_Season < SEASON_NONE ? season_darkening(_vert_color.rgb) : vec4(1.0);
    v_Position = position;

    v_TexCoord = (_vert_tex_diffuse_coord_bias * u_TexCoordShrink) + _vert_tex_diffuse_coord; // FMA for precision
}
