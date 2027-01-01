/**
 * Thin wrapper around the locally bundled skinview3d viewer. Keeps the WebGL
 * canvas alive across panel refreshes and degrades to a static fallback when
 * WebGL or the bundled library is unavailable.
 *
 * Polish layer (v1.2.1):
 * - devicePixelRatio-aware rendering (capped at 2) so the model stays crisp
 *   on HiDPI screens;
 * - rendering pauses while the stage is offscreen (IntersectionObserver),
 *   which skips the GPU work without touching skinview3d's loop;
 * - a soft radial ground shadow under the model, built from constructors
 *   derived from the loaded skin (the bundle does not export Three.js
 *   primitives), so it tracks the feet under zoom and orbit.
 *
 * Equipment layer (v2.3): stylized armor shells + a held-item billboard,
 * driven by GET /api/players/{uuid}/equipment. Armor is rendered as slightly
 * enlarged clones of the body-part meshes tinted per material (original
 * approximation colors — no Mojang textures involved); the held item is a
 * camera-facing slab textured with the player's actual item icon. An equipped
 * elytra switches on skinview3d's built-in animated wings.
 */

/** Stylized armor colors per material family (original approximations). */
const ARMOR_COLORS = {
  leather: 0x9c5a2e,
  chainmail: 0x8e99a4,
  iron: 0xd8dce0,
  golden: 0xe8c33c,
  diamond: 0x4ee0d3,
  netherite: 0x4b4344,
  turtle: 0x4c9a55,
};
const PUMPKIN_COLOR = 0xc17327;
const ARMOR_FALLBACK_COLOR = 0x9aa0a6;

const armorColorFor = (materialKey) => {
  const id = String(materialKey || '').replace(/^minecraft:/, '');
  for (const name of Object.keys(ARMOR_COLORS)) {
    if (id.startsWith(name + '_')) {
      return ARMOR_COLORS[name];
    }
  }
  if (id.startsWith('carved_pumpkin')) {
    return PUMPKIN_COLOR;
  }
  return ARMOR_FALLBACK_COLOR;
};

const PART_NAMES = ['head', 'body', 'rightArm', 'leftArm', 'rightLeg', 'leftLeg'];

/** Multiplies a hex color's channels — subtle per-piece shading so adjacent
 *  armor pieces of the same material stay readable as separate pieces. */
const shade = (color, factor) => {
  const r = Math.min(255, Math.round(((color >> 16) & 0xff) * factor));
  const g = Math.min(255, Math.round(((color >> 8) & 0xff) * factor));
  const b = Math.min(255, Math.round((color & 0xff) * factor));
  return (r << 16) | (g << 8) | b;
};

export function createSkinModel({ stage, canvas, loading, fallback, onReady, onError }) {
  let viewer = null;
  let currentKey = '';
  let rotating = true;
  let disposed = false;

  let renderWrapped = false;
  let originalRender = null;
  let renderPaused = false;
  let visibilityObserver = null;
  let shadowAdded = false;

  let equipment = null;
  let skinReady = false;
  let heldItemMesh = null;
  let heldItemTexture = null;
  let armorTexture = null;

  const showFallback = () => {
    if (disposed) {
      return;
    }
    loading.hidden = true;
    canvas.hidden = true;
    fallback.hidden = false;
    onError?.();
  };

  const showLoading = () => {
    loading.hidden = false;
    fallback.hidden = true;
    canvas.hidden = false;
  };

  /** HiDPI sharpness. skinview3d keeps its own CSS-pixel bookkeeping, so
   *  only the renderer's drawing buffer ratio is touched. */
  const applySharpness = (target) => {
    try {
      const ratio = Math.min(window.devicePixelRatio || 1, 2);
      target.renderer.setPixelRatio(ratio);
    } catch {
      // Sharpness is cosmetic; never fail the viewer over it.
    }
  };

  /**
   * Wraps renderer.render so frames are skipped while the stage is scrolled
   * out of view. The library loop keeps ticking (cheap CPU work) but no GPU
   * work happens until the stage is visible again.
   */
  const wrapRenderForVisibility = (target) => {
    if (renderWrapped || !target?.renderer) {
      return;
    }
    originalRender = target.renderer.render.bind(target.renderer);
    target.renderer.render = (scene, camera) => {
      if (!renderPaused) {
        // Keep the held-item slab facing the camera while the model orbits.
        if (heldItemMesh && heldItemMesh.parent && camera) {
          try {
            heldItemMesh.lookAt(camera.position);
          } catch {
            // Billboard orientation is decorative.
          }
        }
        originalRender(scene, camera);
      }
    };
    renderWrapped = true;
    if ('IntersectionObserver' in window && stage) {
      visibilityObserver = new IntersectionObserver((entries) => {
        renderPaused = !(entries[0]?.isIntersecting ?? true);
      }, { threshold: 0 });
      visibilityObserver.observe(stage);
    }
  };

  /**
   * Soft blob shadow on the ground under the player. The bundle exports only
   * skinview3d classes, so the Mesh/Texture constructors and a base material
   * are derived from the first loaded skin mesh, then a flattened, cloned
   * box geometry carries a radial-gradient canvas texture.
   */
  const addGroundShadow = (target) => {
    if (shadowAdded || !target?.scene) {
      return;
    }
    try {
      let baseMesh = null;
      target.scene.traverse((child) => {
        if (baseMesh || !child.isMesh || !child.geometry || !child.material) {
          return;
        }
        const material = Array.isArray(child.material) ? child.material[0] : child.material;
        if (material && material.map && material.map.constructor) {
          baseMesh = child;
        }
      });
      if (!baseMesh) {
        return;
      }
      const MeshClass = baseMesh.constructor;
      const baseMaterial = Array.isArray(baseMesh.material) ? baseMesh.material[0] : baseMesh.material;

      const geometry = baseMesh.geometry.clone();
      geometry.scale(12, 0.3, 12);

      const TextureClass = baseMaterial.map.constructor;
      const texture = new TextureClass(makeShadowGradientCanvas(128));
      texture.needsUpdate = true;

      const material = baseMaterial.clone();
      material.map = texture;
      material.color?.set?.(0xffffff);
      material.transparent = true;
      material.opacity = 0.55;
      material.alphaTest = 0;
      material.depthWrite = false;

      const shadow = new MeshClass(geometry, material);
      shadow.name = 'pm-ground-shadow';
      shadow.renderOrder = -1;
      target.scene.add(shadow);

      // skinview3d centers the model around the origin, so the feet are NOT
      // at y=0 — find the true floor from the loaded meshes and park the
      // shadow just under it.
      target.scene.updateMatrixWorld(true);
      let feetY = Infinity;
      target.scene.traverse((child) => {
        if (child === shadow || !child.isMesh || !child.geometry) {
          return;
        }
        if (!child.geometry.boundingBox) {
          child.geometry.computeBoundingBox();
        }
        const box = child.geometry.boundingBox;
        const m = child.matrixWorld.elements;
        for (const cx of [box.min.x, box.max.x]) {
          for (const cy of [box.min.y, box.max.y]) {
            for (const cz of [box.min.z, box.max.z]) {
              const y = m[1] * cx + m[5] * cy + m[9] * cz + m[13];
              if (y < feetY) {
                feetY = y;
              }
            }
          }
        }
      });
      shadow.position.y = Number.isFinite(feetY) ? feetY - 0.1 : -16.4;
      shadowAdded = true;
    } catch {
      // The shadow is decorative; the model must never fail because of it.
    }
  };

  const makeShadowGradientCanvas = (size) => {
    const surface = document.createElement('canvas');
    surface.width = size;
    surface.height = size;
    const context = surface.getContext('2d');
    const gradient = context.createRadialGradient(
        size / 2, size / 2, size * 0.08,
        size / 2, size / 2, size / 2);
    gradient.addColorStop(0, 'rgba(0,0,0,0.9)');
    gradient.addColorStop(0.55, 'rgba(0,0,0,0.45)');
    gradient.addColorStop(1, 'rgba(0,0,0,0)');
    context.fillStyle = gradient;
    context.fillRect(0, 0, size, size);
    return surface;
  };

  // ------------------------------------------------------------ equipment

  /** Removes every overlay mesh (armor shells, held item) from the scene. */
  const clearOverlays = (target) => {
    if (!target?.scene) {
      return;
    }
    const toRemove = [];
    target.scene.traverse((child) => {
      if (child.name && (child.name.startsWith('pm-armor-') || child.name.startsWith('pm-held-'))) {
        toRemove.push(child);
      }
    });
    for (const mesh of toRemove) {
      try {
        if (mesh.material && mesh.material.dispose) {
          mesh.material.dispose();
        }
      } catch {
        // A lost context may already have disposed it.
      }
      if (mesh.parent) {
        mesh.parent.remove(mesh);
      }
    }
    if (heldItemTexture && heldItemTexture.dispose) {
      try {
        heldItemTexture.dispose();
      } catch {
        // Ignore.
      }
    }
    if (armorTexture && armorTexture.dispose) {
      try {
        armorTexture.dispose();
      } catch {
        // Ignore.
      }
    }
    heldItemMesh = null;
    heldItemTexture = null;
    armorTexture = null;
  };

  const findPart = (scene, name) => {
    let found = null;
    scene.traverse((child) => {
      if (!found && child.name === name) {
        found = child;
      }
    });
    return found;
  };

  /** The opaque (base-layer) mesh inside a body part group. */
  const innerMeshOf = (partGroup) => {
    if (!partGroup) {
      return null;
    }
    let found = null;
    partGroup.traverse((child) => {
      if (!found && child.isMesh && child.material && !child.material.transparent) {
        found = child;
      }
    });
    return found;
  };

  const findTextureClass = (scene) => {
    let textureClass = null;
    scene.traverse((child) => {
      if (textureClass || !child.isMesh || !child.material) {
        return;
      }
      const material = Array.isArray(child.material) ? child.material[0] : child.material;
      if (material && material.map && material.map.constructor) {
        textureClass = material.map.constructor;
      }
    });
    return textureClass;
  };

  /**
   * Deterministic plate texture for armor shells: subtle per-block brightness
   * variation plus a faint seam grid, so solid-color shells read as armor
   * plating instead of plastic. Original procedural art — nothing Mojang.
   */
  const makeArmorTexture = (TextureClass) => {
    const surface = document.createElement('canvas');
    surface.width = 32;
    surface.height = 32;
    const context = surface.getContext('2d');
    context.fillStyle = '#ffffff';
    context.fillRect(0, 0, 32, 32);
    // 8px plate blocks with deterministic brightness variation.
    for (let y = 0; y < 32; y += 8) {
      for (let x = 0; x < 32; x += 8) {
        const noise = ((x * 73856093) ^ (y * 19349663)) % 26;
        const value = 228 + Math.abs(noise);
        context.fillStyle = `rgb(${value},${value},${value})`;
        context.fillRect(x, y, 8, 8);
      }
    }
    // Darker 2px seams between plates — bold enough to read at panel size.
    context.fillStyle = 'rgba(0,0,0,0.22)';
    for (let i = 0; i < 32; i += 8) {
      context.fillRect(i, 0, 2, 32);
      context.fillRect(0, i, 32, 2);
    }
    const texture = new TextureClass(surface);
    texture.needsUpdate = true;
    texture.magFilter = 1003; // NearestFilter — crisp pixel plates.
    return texture;
  };

  /**
   * Rewrites a standard box geometry's UVs so every face samples the full
   * texture. The skin's atlas UVs would only expose a tiny sub-region of the
   * plate pattern; per-face full sampling makes the plating read on every
   * part regardless of layout. Non-standard geometries are left untouched.
   */
  const remapUvToFullTexture = (geometry) => {
    const uv = geometry.getAttribute('uv');
    if (!uv || uv.count !== 24) {
      return;
    }
    const corners = [[0, 1], [1, 1], [0, 0], [1, 0]];
    for (let face = 0; face < 6; face++) {
      for (let v = 0; v < 4; v++) {
        uv.setXY(face * 4 + v, corners[v][0], corners[v][1]);
      }
    }
    uv.needsUpdate = true;
  };

  /** Clones a body-part mesh into a colored armor shell, slightly enlarged. */
  const addShell = (sourceMesh, color, name, scale, positionOffset) => {
    if (!sourceMesh || !sourceMesh.parent) {
      return;
    }
    const clone = sourceMesh.clone();
    // The clone shares the skin's geometry — give it a private copy before
    // touching UVs, or the body would lose its skin mapping.
    clone.geometry = sourceMesh.geometry.clone();
    remapUvToFullTexture(clone.geometry);
    clone.material = sourceMesh.material.clone();
    clone.material.map = armorTexture;
    if (clone.material.color && clone.material.color.set) {
      clone.material.color.set(color);
    }
    clone.material.transparent = false;
    clone.material.opacity = 1;
    clone.material.polygonOffset = true;
    clone.material.polygonOffsetFactor = -2;
    clone.material.polygonOffsetUnits = -2;
    // Swapping the map (including to null) changes the shader defines —
    // without this the clone keeps sampling the skin texture and renders
    // as an invisible duplicate of the body.
    clone.material.needsUpdate = true;
    clone.name = name;
    const s = sourceMesh.scale;
    clone.scale.set(s.x * scale[0], s.y * scale[1], s.z * scale[2]);
    clone.position.x += positionOffset[0];
    clone.position.y += positionOffset[1];
    clone.position.z += positionOffset[2];
    clone.renderOrder = 3;
    sourceMesh.parent.add(clone);
  };

  /**
   * Boots: a shell covering the lower ~45% of the leg, thicker than the
   * leggings. Positioned from the leg mesh's real bounding box so any pivot
   * convention (centered or top-anchored geometry) lands it on the feet.
   */
  const addBootShell = (legMesh, color, name) => {
    if (!legMesh || !legMesh.parent) {
      return;
    }
    legMesh.geometry.computeBoundingBox();
    const box = legMesh.geometry.boundingBox;
    const s = legMesh.scale;
    const top = legMesh.position.y + box.max.y * s.y;
    const bottom = legMesh.position.y + box.min.y * s.y;
    const height = top - bottom;
    const geoUnitHeight = box.max.y - box.min.y;
    if (!(height > 0) || !(geoUnitHeight > 0)) {
      return;
    }
    const clone = legMesh.clone();
    clone.geometry = legMesh.geometry.clone();
    remapUvToFullTexture(clone.geometry);
    clone.material = legMesh.material.clone();
    clone.material.map = armorTexture;
    if (clone.material.color && clone.material.color.set) {
      clone.material.color.set(color);
    }
    clone.material.transparent = false;
    clone.material.polygonOffset = true;
    clone.material.polygonOffsetFactor = -2;
    clone.material.polygonOffsetUnits = -2;
    clone.material.needsUpdate = true;
    clone.name = name;
    const bootHeight = height * 0.45;
    clone.scale.set(s.x * 1.2, bootHeight / geoUnitHeight, s.z * 1.2);
    clone.position.x = legMesh.position.x;
    clone.position.z = legMesh.position.z;
    clone.position.y = bottom - box.min.y * clone.scale.y;
    clone.renderOrder = 4;
    legMesh.parent.add(clone);
  };

  const loadIconTexture = (iconFile, scene) => new Promise((resolve, reject) => {
    const textureClass = findTextureClass(scene);
    if (!textureClass || !iconFile) {
      reject(new Error('no texture source'));
      return;
    }
    const image = new Image();
    image.onload = () => {
      try {
        const surface = document.createElement('canvas');
        surface.width = 64;
        surface.height = 64;
        const context = surface.getContext('2d');
        context.imageSmoothingEnabled = false;
        context.drawImage(image, 0, 0, 64, 64);
        const texture = new textureClass(surface);
        texture.needsUpdate = true;
        texture.magFilter = 1003; // NearestFilter — keep the pixels crisp.
        resolve(texture);
      } catch (error) {
        reject(error);
      }
    };
    image.onerror = () => reject(new Error('icon load failed'));
    image.src = `/icons/${encodeURIComponent(iconFile)}`;
  });

  /**
   * The held item: a thin slab in the right hand textured with the real item
   * icon. The slab's front face is rewritten to sample the whole icon; it is
   * re-aimed at the camera every frame (see the render wrapper) so it reads
   * like a real held item while the model orbits.
   */
  const addHeldItem = (target, armGroup, armMesh, texture) => {
    if (!armGroup || !armMesh) {
      return;
    }
    const geometry = armMesh.geometry.clone();
    geometry.computeBoundingBox();
    const box = geometry.boundingBox;
    // Unit box faces in three.js order: +x, -x, +y, -y, +z, -z (4 verts each).
    // Paint the +z face with the full icon; collapse the others to one texel.
    const uv = geometry.getAttribute('uv');
    if (uv) {
      for (let face = 0; face < 6; face++) {
        for (let vertex = 0; vertex < 4; vertex++) {
          const index = face * 4 + vertex;
          if (face === 4) {
            const corners = [[0, 1], [1, 1], [0, 0], [1, 0]];
            uv.setXY(index, corners[vertex][0], corners[vertex][1]);
          } else {
            uv.setXY(index, 0.02, 0.02);
          }
        }
      }
      uv.needsUpdate = true;
    }
    const material = armMesh.material.clone();
    material.map = texture;
    material.transparent = true;
    material.alphaTest = 0.1;
    material.polygonOffset = true;
    material.polygonOffsetFactor = -3;
    material.polygonOffsetUnits = -3;
    material.needsUpdate = true;
    const mesh = new (armMesh.constructor)(geometry, material);
    mesh.name = 'pm-held-item';
    mesh.renderOrder = 5;
    // Hand position: the bottom of the arm mesh's WORLD bounding box, mapped
    // back into arm-group space — robust to any pivot convention — then nudged
    // up and forward so the item sits in the fist, not inside the sleeve.
    mesh.scale.set(5, 5, 0.5);
    try {
      armMesh.updateWorldMatrix(true, false);
      const worldBox = box.clone().applyMatrix4(armMesh.matrixWorld);
      const Vector3Class = armMesh.position.constructor;
      const hand = new Vector3Class(
          (worldBox.min.x + worldBox.max.x) / 2,
          worldBox.min.y,
          (worldBox.min.z + worldBox.max.z) / 2,
      );
      armGroup.updateWorldMatrix(true, false);
      armGroup.worldToLocal(hand);
      mesh.position.set(hand.x, hand.y + 1.4, hand.z + 2.6);
    } catch {
      mesh.position.set(0, -6, 3);
    }
    armGroup.add(mesh);
    heldItemMesh = mesh;
    heldItemTexture = texture;
  };

  const applyEquipment = (target) => {
    if (!target || target.disposed || !skinReady) {
      return;
    }
    try {
      clearOverlays(target);
      const scene = target.scene;
      const parts = {};
      for (const name of PART_NAMES) {
        parts[name] = findPart(scene, name);
      }
      const slots = (equipment && equipment.slots) || {};

      // One shared plate texture per apply run; cleared with the shells.
      const textureClass = findTextureClass(scene);
      if (textureClass) {
        try {
          armorTexture = makeArmorTexture(textureClass);
        } catch {
          armorTexture = null;
        }
      }

      // Elytra: skinview3d's built-in animated wings take over the chest slot.
      const chestItem = slots.chestplate;
      const elytraEquipped = Boolean(chestItem)
        && /(^|:)elytra$/.test(String(chestItem.material || ''));
      const elytra = findPart(scene, 'elytra');
      if (elytra && elytra.parent) {
        try {
          elytra.parent.backEquipment = elytraEquipped ? 'elytra' : null;
        } catch {
          elytra.visible = elytraEquipped;
        }
      }

      const helmet = slots.helmet;
      const chestplate = elytraEquipped ? null : chestItem;
      const leggings = slots.leggings;
      const boots = slots.boots;

      // Per-piece lightness steps keep same-material pieces readable as
      // separate pieces (helmet brightest, leggings darkest).
      if (helmet) {
        addShell(innerMeshOf(parts.head), armorColorFor(helmet.material), 'pm-armor-helmet', [1.14, 1.14, 1.14], [0, 0, 0]);
      }
      if (chestplate) {
        const color = shade(armorColorFor(chestplate.material), 0.87);
        addShell(innerMeshOf(parts.body), color, 'pm-armor-chest', [1.18, 1.14, 1.18], [0, 0, 0]);
        addShell(innerMeshOf(parts.rightArm), color, 'pm-armor-arm-r', [1.16, 1.02, 1.16], [0, 0, 0]);
        addShell(innerMeshOf(parts.leftArm), color, 'pm-armor-arm-l', [1.16, 1.02, 1.16], [0, 0, 0]);
      }
      if (leggings) {
        const color = shade(armorColorFor(leggings.material), 0.73);
        addShell(innerMeshOf(parts.rightLeg), color, 'pm-armor-leg-r', [1.14, 1.03, 1.14], [0, 0, 0]);
        addShell(innerMeshOf(parts.leftLeg), color, 'pm-armor-leg-l', [1.14, 1.03, 1.14], [0, 0, 0]);
      }
      if (boots) {
        const color = shade(armorColorFor(boots.material), 0.85);
        addBootShell(innerMeshOf(parts.rightLeg), color, 'pm-armor-boot-r');
        addBootShell(innerMeshOf(parts.leftLeg), color, 'pm-armor-boot-l');
      }

      const hand = slots.mainHand;
      if (hand && hand.icon) {
        const armGroup = parts.rightArm;
        const armMesh = innerMeshOf(armGroup);
        if (armGroup && armMesh) {
          const keyAtRequest = currentEquipmentKey();
          loadIconTexture(hand.icon, scene).then((texture) => {
            // Drop the texture if the equipment changed while it loaded.
            if (disposed || !viewer || viewer.disposed || currentEquipmentKey() !== keyAtRequest) {
              if (texture && texture.dispose) {
                texture.dispose();
              }
              return;
            }
            addHeldItem(viewer, armGroup, armMesh, texture);
          }).catch(() => {
            // A missing icon just means no held item on the model.
          });
        }
      }
    } catch {
      // Equipment overlays are decorative; the model must never fail because of them.
    }
  };

  const currentEquipmentKey = () => {
    const slots = (equipment && equipment.slots) || {};
    const hand = slots.mainHand;
    return JSON.stringify([
      slots.helmet?.material, slots.chestplate?.material, slots.leggings?.material,
      slots.boots?.material, hand?.icon || null,
    ]);
  };

  const setEquipment = (next) => {
    equipment = next && next.slots ? next : null;
    if (viewer && !viewer.disposed) {
      applyEquipment(viewer);
    }
  };

  const ensureViewer = () => {
    if (viewer) {
      return viewer;
    }
    const lib = window.skinview3d;
    if (!lib || typeof lib.SkinViewer !== 'function') {
      throw new Error('The bundled 3D viewer did not load.');
    }
    const bounds = stage.getBoundingClientRect();
    const width = Math.max(180, Math.min(260, Math.round(bounds.width || 240)));
    const height = Math.round(width * 1.32);
    viewer = new lib.SkinViewer({
      canvas,
      width,
      height,
      model: 'default',
      animation: new lib.IdleAnimation(),
      enableControls: true,
      zoom: 0.9,
    });
    viewer.autoRotate = rotating;
    viewer.autoRotateSpeed = 0.8;
    applySharpness(viewer);
    wrapRenderForVisibility(viewer);
    return viewer;
  };

  const load = ({ url, variant = 'classic' }) => {
    if (disposed) {
      return;
    }
    const key = `${url}|${variant}`;
    if (key === currentKey && viewer && !viewer.disposed) {
      return;
    }
    currentKey = key;
    // A new skin means the previous overlays are stale — drop them now so no
    // armor flashes on the wrong player while the new skin loads.
    if (viewer && !viewer.disposed) {
      clearOverlays(viewer);
    }
    skinReady = false;
    showLoading();
    try {
      const active = ensureViewer();
      const model = variant === 'slim' ? 'slim' : 'default';
      active.loadSkin(url, { model })
        .then(() => {
          if (disposed || key !== currentKey) {
            return;
          }
          loading.hidden = true;
          fallback.hidden = true;
          canvas.hidden = false;
          addGroundShadow(active);
          skinReady = true;
          applyEquipment(active);
          onReady?.();
        })
        .catch(() => {
          if (!disposed && key === currentKey) {
            showFallback();
          }
        });
    } catch {
      showFallback();
    }
  };

  const setRotating = (next) => {
    rotating = Boolean(next);
    if (viewer) {
      viewer.autoRotate = rotating;
    }
  };

  const resetView = () => {
    if (viewer) {
      viewer.resetCameraPose();
    }
  };

  const resize = () => {
    if (!viewer || disposed) {
      return;
    }
    applySharpness(viewer);
    const bounds = stage.getBoundingClientRect();
    if (!bounds.width || !bounds.height) {
      return;
    }
    const width = Math.max(180, Math.min(260, Math.round(bounds.width)));
    const height = Math.round(width * 1.32);
    if (Math.abs(width - viewer.width) > 2 || Math.abs(height - viewer.height) > 2) {
      viewer.setSize(width, height);
    }
  };

  const dispose = () => {
    disposed = true;
    if (visibilityObserver) {
      visibilityObserver.disconnect();
      visibilityObserver = null;
    }
    if (renderWrapped && viewer?.renderer && originalRender) {
      viewer.renderer.render = originalRender;
      renderWrapped = false;
      originalRender = null;
    }
    if (viewer) {
      clearOverlays(viewer);
      try {
        viewer.dispose();
      } catch {
        // Ignore cleanup failures from a lost WebGL context.
      }
      viewer = null;
    }
    currentKey = '';
    shadowAdded = false;
    skinReady = false;
  };

  return { load, setRotating, resetView, resize, dispose, setEquipment, isRotating: () => rotating };
}