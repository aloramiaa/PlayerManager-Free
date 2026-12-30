/**
 * Thin wrapper around the locally bundled skinview3d viewer. Keeps the WebGL
 * canvas alive across panel refreshes and degrades to a static fallback when
 * WebGL or the bundled library is unavailable.
 */
export function createSkinModel({ stage, canvas, loading, fallback, onReady, onError }) {
  let viewer = null;
  let currentKey = '';
  let rotating = true;
  let disposed = false;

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
    if (viewer) {
      try {
        viewer.dispose();
      } catch {
        // Ignore cleanup failures from a lost WebGL context.
      }
      viewer = null;
    }
    currentKey = '';
  };

  return { load, setRotating, resetView, resize, dispose, isRotating: () => rotating };
}
