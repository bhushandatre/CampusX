import { useState, type FormEvent } from 'react'
import { useNavigate, useSearchParams } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import { api } from '../api'
import { PageHeader } from '../components/Layout'
import { PriceCompareResult } from '../components/PriceCompare'
import { Button, ErrorBox, Input, PageSpinner } from '../components/ui'
import { BackIcon } from '../components/icons'

/** "What does this cost online?" for anything a student wants to buy. */
export function ComparePage() {
  const navigate = useNavigate()
  const [params, setParams] = useSearchParams()
  const q = params.get('q') ?? ''
  const [text, setText] = useState(q)
  const result = useQuery({ queryKey: ['prices', q], queryFn: () => api.priceCompare(q), enabled: q.length >= 2, staleTime: 600_000 })

  function submit(e: FormEvent) {
    e.preventDefault()
    if (text.trim().length >= 2) setParams({ q: text.trim() })
  }

  const back = <button onClick={() => navigate(-1)} className="-ml-2 rounded-lg p-2 hover:bg-line/50" aria-label="Back"><BackIcon /></button>
  return (
    <div>
      <PageHeader title="Compare prices online" left={back} />
      <div className="space-y-4 px-4 py-4">
        <form onSubmit={submit} className="flex gap-2">
          <Input value={text} onChange={(e) => setText(e.target.value)} placeholder="e.g. Casio fx-991EX, boAt Rockerz 450" maxLength={120} />
          <Button type="submit">Compare</Button>
        </form>
        <p className="text-xs text-muted">Check the best new price before buying on campus, then go straight to the store.</p>
        {q && (result.isPending ? <PageSpinner /> : result.isError ? <ErrorBox error={result.error} /> : <PriceCompareResult data={result.data} />)}
      </div>
    </div>
  )
}
