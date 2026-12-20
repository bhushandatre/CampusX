import { useEffect, useState, type FormEvent } from 'react'
import { useNavigate, useParams } from 'react-router'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { api, ApiRequestError, uploadImage } from '../api'
import type { ListingType, LostFoundKind } from '../types'
import { PageHeader } from '../components/Layout'
import { Button, ErrorBox, Field, Input, PageSpinner, TextArea } from '../components/ui'
import { BackIcon, CameraIcon, LifebuoyIcon, TagIcon, XIcon } from '../components/icons'
import { validatePhoto } from '../components/PhotoUploader'
import { useT } from '../i18n'

/** Create a listing (with up to 3 photos) or edit an existing one (/listings/:id/edit). */
export function ListingFormPage() {
  const t = useT()
  const params = useParams()
  const editId = params.id ? Number(params.id) : null
  const navigate = useNavigate()
  const queryClient = useQueryClient()

  const categories = useQuery({ queryKey: ['categories'], queryFn: api.categories, staleTime: Infinity })
  const existing = useQuery({ queryKey: ['listing', editId], queryFn: () => api.listing(editId!), enabled: editId != null })

  const [type, setType] = useState<ListingType>('LOST_FOUND')
  const [kind, setKind] = useState<LostFoundKind | null>(null)
  const [title, setTitle] = useState('')
  const [description, setDescription] = useState('')
  const [categoryId, setCategoryId] = useState<number | ''>('')
  const [price, setPrice] = useState('')
  const [location, setLocation] = useState('')
  const [question, setQuestion] = useState('')
  const [photos, setPhotos] = useState<File[]>([])
  const [error, setError] = useState<unknown>(null)
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({})
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    const l = existing.data
    if (!l) return
    setType(l.type)
    setKind(l.kind)
    setTitle(l.title)
    setDescription(l.description)
    setCategoryId(l.categoryId)
    setPrice(l.price != null ? String(l.price) : '')
    setLocation(l.locationText ?? '')
    setQuestion(l.verificationQuestion ?? '')
  }, [existing.data])

  if (editId != null && existing.isPending) return <PageSpinner />

  function addPhotos(files: FileList | null) {
    if (!files) return
    const next = [...photos, ...Array.from(files)].slice(0, 3)
    const invalid = next.map(validatePhoto).find(Boolean)
    if (invalid) return setError(new Error(invalid))
    setError(null)
    setPhotos(next)
  }

  async function submit(e: FormEvent) {
    e.preventDefault()
    if (editId == null && type === 'LOST_FOUND' && !kind) {
      setError(new Error(t('Choose whether you lost this item or found it.')))
      return
    }
    setBusy(true)
    setError(null)
    setFieldErrors({})
    const body = {
      type,
      kind: type === 'LOST_FOUND' ? kind : null,
      title: title.trim(),
      description: description.trim(),
      categoryId: Number(categoryId),
      price: type === 'SALE' && price ? Number(price) : null,
      locationText: location.trim() || null,
      verificationQuestion: type === 'LOST_FOUND' && kind === 'FOUND' ? question.trim() || null : null,
    }
    try {
      let id: number
      if (editId != null) {
        const updated = await api.updateListing(editId, existing.data!.version, {
          title: body.title, description: body.description, categoryId: body.categoryId,
          price: body.price ?? undefined, locationText: body.locationText ?? undefined,
          verificationQuestion: kind === 'FOUND' ? question.trim() : undefined,
        })
        id = updated.id
      } else {
        id = (await api.createListing(body)).id
        for (const p of photos) await uploadImage(id, p)
      }
      queryClient.invalidateQueries({ queryKey: ['listings'] })
      queryClient.invalidateQueries({ queryKey: ['listing', id] })
      navigate(`/listings/${id}`, { replace: true })
    } catch (err) {
      if (err instanceof ApiRequestError && err.code === 'STALE_VERSION') {
        setError(new Error(t('This listing changed while you were editing. Reload the page and try again.')))
      } else {
        setError(err)
      }
      if (err instanceof ApiRequestError && err.fieldErrors) setFieldErrors(err.fieldErrors)
    } finally {
      setBusy(false)
    }
  }

  const back = <button onClick={() => navigate(-1)} className="-ml-2 rounded-lg p-2 hover:bg-line/50" aria-label={t('Back')}><BackIcon /></button>
  return (
    <div>
      <PageHeader title={editId ? t('Edit listing') : t('New listing')} left={back} />
      <form onSubmit={submit} className="mx-auto max-w-xl space-y-5 px-4 py-5">
        {editId == null && (
          <div className="grid grid-cols-2 gap-3">
            <TypeOption active={type === 'LOST_FOUND'} onClick={() => setType('LOST_FOUND')} icon={<LifebuoyIcon />}
              title={t('Lost or found')} text={t('Help it get back to its owner')} />
            <TypeOption active={type === 'SALE'} onClick={() => setType('SALE')} icon={<TagIcon />}
              title={t('Sell something')} text={t('Books, cycles, gadgets…')} />
          </div>
        )}

        {editId == null && type === 'LOST_FOUND' && (
          <div>
            <span className="mb-1.5 block text-sm font-medium">{t('What happened?')}</span>
            <div className="flex gap-1 rounded-xl bg-line/60 p-1" role="radiogroup" aria-label={t('Lost or found')}>
              {([['LOST', '😟 I lost something'], ['FOUND', '🙌 I found something']] as const).map(([k, label]) => (
                <button key={k} type="button" role="radio" aria-checked={kind === k} onClick={() => { setKind(k); setError(null) }}
                  className={`flex-1 rounded-lg py-2 text-sm font-semibold transition ${kind === k ? (k === 'LOST' ? 'bg-card text-lost shadow-sm' : 'bg-card text-ok shadow-sm') : 'text-muted'}`}>
                  {t(label)}
                </button>
              ))}
            </div>
            {kind && (
              <p className="mt-1.5 text-xs text-muted">
                {kind === 'LOST'
                  ? t("We'll alert you if someone posts a matching found item.")
                  : t("We'll alert the owner if their lost post looks like this.")}
              </p>
            )}
          </div>
        )}

        {editId == null && (
          <div>
            <span className="mb-1.5 block text-sm font-medium">{t('Photos')} <span className="font-normal text-muted">{t('(up to 3, JPEG/PNG, 2 MB each)')}</span></span>
            <div className="flex gap-2">
              {photos.map((p, i) => (
                <div key={i} className="relative h-24 w-24 overflow-hidden rounded-xl border border-line">
                  <img src={URL.createObjectURL(p)} alt="" className="h-full w-full object-cover" />
                  <button type="button" onClick={() => setPhotos(photos.filter((_, j) => j !== i))}
                    className="absolute right-1 top-1 rounded-full bg-ink/70 p-0.5 text-white" aria-label={t('Remove photo')}>
                    <XIcon width={14} height={14} />
                  </button>
                </div>
              ))}
              {photos.length < 3 && (
                <label className="flex h-24 w-24 cursor-pointer flex-col items-center justify-center rounded-xl border border-dashed border-brand/40 bg-brand-soft/50 text-brand">
                  <CameraIcon />
                  <span className="mt-1 text-xs font-semibold">{t('Add')}</span>
                  <input type="file" accept="image/jpeg,image/png" multiple hidden onChange={(e) => addPhotos(e.target.files)} />
                </label>
              )}
            </div>
          </div>
        )}

        <Field label={t('Title')} error={fieldErrors.title}>
          <Input value={title} onChange={(e) => setTitle(e.target.value)} required maxLength={120}
            placeholder={t(type === 'SALE' ? 'Hero Sprint cycle, 26 inch' : kind === 'LOST' ? 'Lost: black leather wallet' : 'Found: black wallet near canteen')} />
        </Field>
        <Field label={t('Description')} error={fieldErrors.description}>
          <TextArea value={description} onChange={(e) => setDescription(e.target.value)} required rows={4} maxLength={5000}
            placeholder={t(type === 'SALE' ? 'Condition, age, why you are selling…' : 'Where and when, any identifying details…')} />
        </Field>
        <div className="grid grid-cols-2 gap-3">
          <Field label={t('Category')} error={fieldErrors.categoryId}>
            <select value={categoryId} onChange={(e) => setCategoryId(e.target.value ? Number(e.target.value) : '')} required
              className="h-11 w-full rounded-xl border border-line bg-card px-3 text-[15px] outline-none focus:border-brand">
              <option value="">{t('Choose…')}</option>
              {categories.data?.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
            </select>
          </Field>
          {type === 'SALE' ? (
            <Field label={t('Price (₹)')} error={fieldErrors.price}>
              <Input type="number" inputMode="decimal" min="1" step="1" value={price} onChange={(e) => setPrice(e.target.value)} required placeholder="2500" />
            </Field>
          ) : <div />}
        </div>
        <Field label={t('Location')} hint={t('Where to find it or meet, e.g. Library, Hostel B')} error={fieldErrors.locationText}>
          <Input value={location} onChange={(e) => setLocation(e.target.value)} maxLength={200} placeholder={t('Central library, 2nd floor')} />
        </Field>

        {type === 'LOST_FOUND' && kind === 'FOUND' && (
          <Field label={t('Secret question (optional)')} error={fieldErrors.verificationQuestion}
            hint={t("Ask something only the real owner knows. You'll see their answer before you hand it over.")}>
            <Input value={question} onChange={(e) => setQuestion(e.target.value)} maxLength={200}
              placeholder={t('What name is written on the back?')} />
          </Field>
        )}

        <ErrorBox error={Object.keys(fieldErrors).length ? null : error} />
        <Button type="submit" variant="accent" loading={busy} className="w-full">
          {editId ? t('Save changes') : busy && photos.length ? t('Uploading photos…') : t('Post listing')}
        </Button>
      </form>
    </div>
  )
}

function TypeOption({ active, onClick, icon, title, text }: { active: boolean; onClick: () => void; icon: React.ReactNode; title: string; text: string }) {
  return (
    <button type="button" onClick={onClick}
      className={`rounded-2xl border-2 p-3.5 text-left transition ${active ? 'border-brand bg-brand-soft' : 'border-line bg-card'}`}>
      <span className={active ? 'text-brand' : 'text-muted'}>{icon}</span>
      <p className="mt-2 font-semibold">{title}</p>
      <p className="text-xs text-muted">{text}</p>
    </button>
  )
}
