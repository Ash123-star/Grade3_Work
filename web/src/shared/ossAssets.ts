import { onMounted, ref, type Ref } from 'vue';

interface AssetItem {
  path: string;
  hash: string;
  size: number;
  mime: string;
}

interface AssetManifest {
  release: string;
  items: AssetItem[];
}

let manifestPromise: Promise<AssetManifest | null> | null = null;

function loadManifest(): Promise<AssetManifest | null> {
  if (!manifestPromise) {
    manifestPromise = fetch('/api/assets/manifest', { cache: 'no-cache' })
      .then((res) => (res.ok ? (res.json() as Promise<AssetManifest>) : null))
      .catch(() => null);
  }
  return manifestPromise;
}

/**
 * Progressive OSS asset resolver for `web/src/assets/*`.
 * Renders the Vite-bundled fallback immediately so first paint never flickers or breaks offline,
 * and upgrades to the versioned `/api/assets/{release}/{path}` URL when an OSS release is published.
 */
export function useOssAsset(logicalPath: string, fallbackUrl: string): Ref<string> {
  const src = ref(fallbackUrl);
  onMounted(() => {
    void loadManifest().then(async (manifest) => {
      if (!manifest?.release || !/^[a-zA-Z0-9_-]{1,80}$/.test(manifest.release)) return;
      if (!Array.isArray(manifest.items) || !manifest.items.some((item) => item?.path === logicalPath)) return;
      const encoded = logicalPath
        .split('/')
        .map((seg) => encodeURIComponent(seg))
        .join('/');
      const url = `/api/assets/${manifest.release}/${encoded}`;
      const image = new Image();
      image.src = url;
      try {
        await image.decode();
        src.value = url;
      } catch {
        // A published manifest can outlive a reachable or decodable object.
      }
    });
  });
  return src;
}
