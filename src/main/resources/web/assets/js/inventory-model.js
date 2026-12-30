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
 */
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
      try {
        viewer.dispose();
      } catch {
        // Ignore cleanup failures from a lost WebGL context.
      }
      viewer = null;
    }
    currentKey = '';
    shadowAdded = false;
  };

  return { load, setRotating, resetView, resize, dispose, isRotating: () => rotating };
}