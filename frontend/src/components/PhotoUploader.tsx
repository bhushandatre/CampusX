import { useRef, useState } from 'react'
import { uploadImage } from '../api'
import { CameraIcon } from './icons'
import { ErrorBox, Spinner } from './ui'

const MAX_BYTES = 2 * 1024 * 1024
const TYPES = ['image/jpeg', 'image/png']

/** Checks the same rules as the server (JPEG/PNG, 2 MB) before asking for an upload URL. */
export function validatePhoto(file: File): string | null {
  if (!TYPES.includes(file.type)) return `${file.name}: only JPEG or PNG photos`
  if (file.size > MAX_BYTES) return `${file.name}: photos must be under 2 MB`
  return null
}

export function PhotoUploader({ listingId, remaining, onUploaded }: { listingId: number; remaining: number; onUploaded: () => void }) {
  const input = useRef<HTMLInputElement>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)

  async function onFiles(files: FileList | null) {
    if (!files?.length) return
    setError(null)
    const chosen = Array.from(files).slice(0, remaining)
    const invalid = chosen.map(validatePhoto).find(Boolean)
    if (invalid) return setError(new Error(invalid))
    setBusy(true)
    try {
      for (const f of chosen) await uploadImage(listingId, f)
      onUploaded()
    } catch (e) {
      setError(e)
    } finally {
      setBusy(false)
      if (input.current) input.current.value = ''
    }
  }

  return (
    <div className="space-y-2">
      <button type="button" onClick={() => input.current?.click()} disabled={busy}
        className="flex w-full items-center justify-center gap-2 rounded-xl border border-dashed border-brand/40 bg-brand-soft/50 py-3 text-sm font-semibold text-brand">
        {busy ? <Spinner small /> : <CameraIcon width={18} height={18} />}
        {busy ? 'Uploading…' : `Add photos (${remaining} left)`}
      </button>
      <input ref={input} type="file" accept="image/jpeg,image/png" multiple hidden onChange={(e) => onFiles(e.target.files)} />
      <ErrorBox error={error} />
    </div>
  )
}
