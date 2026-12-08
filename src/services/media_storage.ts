const DB_NAME = 'pd_player_media_db';
const DB_VERSION = 1;
const STORE_NAME = 'files';

const memoryFallback = new Map<string, Blob>();

function openDatabase(): Promise<IDBDatabase | null> {
  if (typeof indexedDB === 'undefined') {
    return Promise.resolve(null);
  }
  return new Promise((resolve) => {
    try {
      const request = indexedDB.open(DB_NAME, DB_VERSION);
      request.onupgradeneeded = () => {
        const db = request.result;
        if (!db.objectStoreNames.contains(STORE_NAME)) {
          db.createObjectStore(STORE_NAME);
        }
      };
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
}

export async function saveMediaBlob(
  storedName: string,
  blob: Blob,
): Promise<void> {
  memoryFallback.set(storedName, blob);
  const db = await openDatabase();
  if (!db) return;
  await new Promise<void>((resolve, reject) => {
    const tx = db.transaction(STORE_NAME, 'readwrite');
    tx.objectStore(STORE_NAME).put(blob, storedName);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error ?? new Error('Could not save media file.'));
  });
}

export async function getMediaBlob(storedName: string): Promise<Blob | null> {
  const cached = memoryFallback.get(storedName);
  if (cached) return cached;
  const db = await openDatabase();
  if (!db) return null;
  return new Promise((resolve) => {
    const tx = db.transaction(STORE_NAME, 'readonly');
    const req = tx.objectStore(STORE_NAME).get(storedName);
    req.onsuccess = () => {
      const result = req.result;
      if (result instanceof Blob) {
        memoryFallback.set(storedName, result);
        resolve(result);
      } else {
        resolve(null);
      }
    };
    req.onerror = () => resolve(null);
  });
}

export async function hasMediaBlob(storedName: string): Promise<boolean> {
  if (memoryFallback.has(storedName)) return true;
  const blob = await getMediaBlob(storedName);
  return blob !== null;
}

export async function copyMediaBlob(
  sourceStoredName: string,
  targetStoredName: string,
): Promise<number> {
  const blob = await getMediaBlob(sourceStoredName);
  if (!blob) {
    throw new Error('Original media file could not be read from local storage.');
  }
  await saveMediaBlob(targetStoredName, blob);
  return blob.size;
}

export async function deleteMediaBlob(storedName: string): Promise<void> {
  memoryFallback.delete(storedName);
  const db = await openDatabase();
  if (!db) return;
  await new Promise<void>((resolve) => {
    const tx = db.transaction(STORE_NAME, 'readwrite');
    tx.objectStore(STORE_NAME).delete(storedName);
    tx.oncomplete = () => resolve();
    tx.onerror = () => resolve();
  });
}
