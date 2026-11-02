import { mediaComplete, mediaInit, type MediaKind } from "./api";

const THUMB_SIZE = 360;

const BY_EXTENSION: Record<string, string> = {
  jpg: "image/jpeg",
  jpeg: "image/jpeg",
  png: "image/png",
  webp: "image/webp",
  heic: "image/heic",
  heif: "image/heif",
  gif: "image/gif",
  mp4: "video/mp4",
  mov: "video/quicktime",
  webm: "video/webm",
  "3gp": "video/3gpp",
  mkv: "video/x-matroska",
};

/** Some camera apps return files without a MIME type, so fall back to the extension. */
function contentTypeOf(file: File): string {
  if (file.type) return file.type;
  return BY_EXTENSION[file.name.split(".").pop()?.toLowerCase() ?? ""] ?? "";
}

function drawToJpeg(source: CanvasImageSource, width: number, height: number): Promise<Blob | null> {
  const scale = Math.min(1, THUMB_SIZE / Math.max(width, height));
  const canvas = document.createElement("canvas");
  canvas.width = Math.max(1, Math.round(width * scale));
  canvas.height = Math.max(1, Math.round(height * scale));
  canvas.getContext("2d")?.drawImage(source, 0, 0, canvas.width, canvas.height);
  return new Promise((resolve) => canvas.toBlob(resolve, "image/jpeg", 0.8));
}

async function photoThumb(file: File): Promise<Blob | null> {
  const bitmap = await createImageBitmap(file);
  try {
    return await drawToJpeg(bitmap, bitmap.width, bitmap.height);
  } finally {
    bitmap.close();
  }
}

function videoThumb(file: File): Promise<Blob | null> {
  return new Promise((resolve) => {
    const url = URL.createObjectURL(file);
    const video = document.createElement("video");
    const done = (blob: Blob | null) => {
      URL.revokeObjectURL(url);
      resolve(blob);
    };
    video.muted = true;
    video.playsInline = true;
    video.preload = "auto";
    video.onerror = () => done(null);
    video.onloadedmetadata = () => {
      video.currentTime = Math.min(1, (video.duration || 0) / 2);
    };
    video.onseeked = () => drawToJpeg(video, video.videoWidth, video.videoHeight).then(done, () => done(null));
    video.src = url;
  });
}

/** A small JPEG preview, or null when the format cannot be decoded here (e.g. HEIC on desktop). */
async function makeThumb(file: File, kind: MediaKind): Promise<Blob | null> {
  try {
    return kind === "photo" ? await photoThumb(file) : await videoThumb(file);
  } catch {
    return null;
  }
}

function put(url: string, body: Blob, contentType: string, onProgress?: (fraction: number) => void): Promise<void> {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open("PUT", url);
    xhr.setRequestHeader("Content-Type", contentType);
    xhr.upload.onprogress = (e) => e.lengthComputable && onProgress?.(e.loaded / e.total);
    xhr.onload = () =>
      xhr.status >= 200 && xhr.status < 300 ? resolve() : reject(new Error(`Хранилище ответило кодом ${xhr.status}`));
    xhr.onerror = () =>
      reject(new Error("Не удалось отправить файл в хранилище (проверьте CORS на бакете B2 и сеть)"));
    xhr.send(body);
  });
}

/** Uploads one file to B2 through a presigned URL. Nothing is written to the device gallery. */
export async function uploadMedia(file: File, onProgress?: (fraction: number) => void): Promise<void> {
  const contentType = contentTypeOf(file);
  const kind: MediaKind | null = contentType.startsWith("image/")
    ? "photo"
    : contentType.startsWith("video/")
      ? "video"
      : null;
  if (!kind) throw new Error(`Неподдерживаемый тип файла: ${file.name}`);

  const thumb = await makeThumb(file, kind);
  const target = await mediaInit({
    kind,
    contentType,
    size: file.size,
    takenAt: file.lastModified || Date.now(),
    thumb: thumb !== null,
  });
  await put(target.upload_url, file, contentType, onProgress);
  if (thumb && target.thumb_upload_url) await put(target.thumb_upload_url, thumb, "image/jpeg");
  await mediaComplete(target.id);
}
