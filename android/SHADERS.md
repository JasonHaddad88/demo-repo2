# Shader audit: Rigs of Rods on OpenGL ES

Android's GPUs run **GLSL ES** only. Our OGRE build uses the GLES2 render system, which can't load
the Cg plugin, and the HLSL and desktop GLSL programs need converting. This audit covers RoR's
`resources/` folder at the pinned commit `c504904`. It counts shader-program declarations and traces
which materials use them. Re-run the commands in this file's history to update it.

## Summary

| Language | Programs | Usable on Android? |
|---|---:|---|
| Cg | 72 | ❌ No Cg on GLES |
| HLSL | 20 | ❌ (Direct3D only) |
| GLSL (desktop) | 20 | ⚠️ Needs conversion to GLSL ES (mostly mechanical) |
| GLSL ES | 5 | ✅ |
| unified (picks a per-language variant) | 25 | ✅ once a GLSL ES variant is added |

## Where the Cg programs are, and what they do

| Folder or file | Cg | Has GLSL ES? | Feature | Android plan |
|---|---:|---|---|---|
| `OgreCore/StdQuad_vp.program` | 5 | ✅ (5) | full-screen quads (compositors, UI) | Works as-is |
| `caelum/*` (10 files) | 26 | ❌ | Caelum sky: clouds, haze, fog, stars, rain | **Off on Android at first**: use another sky mode (below), port later |
| `managed_materials/nicemetal_mm.program` | 10 | ❌ | **Vehicle paint/metal** (`managed_mats_vehicles_nicemetal*.material`) | **Port first**: needed for vehicles to look right |
| `materials/general.program` | 11 | ❌ | ambient/diffuse/shadowed lighting in `general.material` | Port, or move those materials to the RTShaderSystem |
| `managed_materials/shadows/pssm/on/depthshadows.program` | 5 | ❌ | PSSM depth shadows | **Shadows off on Android at first**, port later |
| `materials/nicemetal.program` | 10 | ❌ | non-managed copy of nicemetal | Nothing outside the file references it; skip |
| `materials/fresnel.material` | 3 | ❌ | fresnel reflect/refract example | Nothing outside the file references it; skip |
| `materials/grass.material` | 2 | ❌ | waving grass | Turn vegetation down on Android, port later |

Other shader users that aren't Cg:
- **SkyX sky** (`resources/SkyX`): 19 desktop-GLSL programs plus HLSL, behind `unified`. Converting
  them to GLSL ES is mostly mechanical: precision qualifiers, `attribute`/`varying`, and texture
  function names.
- **Terrain**: RoR already drives OGRE's terrain materials through the RTShaderSystem
  (`TerrainObjectManager.cpp`). The RTSS generates GLSL ES itself, so terrain should need no
  hand-written shaders.

## Plan

1. **First boot (milestone 3).** Ship Android defaults that avoid Cg:
   - `gfx_sky_mode`: SANDSTORM, the basic sky (not Caelum or SkyX)
   - `gfx_shadow_type`: none
   - `gfx_vegetation_mode`: none
   - `gfx_water_mode`: basic

   Vehicles still need **nicemetal_mm** (10 programs) for correct paint. Until it's ported, they fall
   back to whatever technique OGRE can use, possibly fixed-function or untextured.
2. **Vehicles look right:** port `nicemetal_mm.program` and `general.program` (21 programs) to GLSL
   ES, adding `unified` wrappers so desktop keeps Cg/HLSL.
3. **Sky and effects:** convert SkyX's GLSL to GLSL ES (19 programs). That makes SkyX the Android
   sky, and Caelum (26 Cg programs) can stay off. Then port PSSM shadows (5) and grass (2) where
   phones are fast enough.

All told, about 47 programs need porting for full visual parity: 21 Cg + 19 GLSL + 5 shadows + 2
grass. Leaving Caelum and the unused copies out saves 39 more.
