import { useEffect } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { api, tokenStore } from './api'

interface MessageEvent { type: 'message'; conversationId: string; listingId: number; senderId: number; preview: string }

/**
 * One WebSocket per signed-in tab (/ws?token=...). The server pushes {type:"message"} when a chat message
 * arrives; we refetch that conversation and the inbox. Reconnects with backoff; before reconnecting it calls
 * /users/me, which refreshes an expired access token. Polling stays on as a slow fallback.
 */
export function useRealtime(enabled: boolean) {
  const queryClient = useQueryClient()
  useEffect(() => {
    if (!enabled) return
    let socket: WebSocket | null = null
    let stopped = false
    let attempt = 0
    let ping: number | undefined
    let retry: number | undefined

    const connect = () => {
      const token = tokenStore.get()?.accessToken
      if (!token || stopped) return
      const proto = location.protocol === 'https:' ? 'wss' : 'ws'
      socket = new WebSocket(`${proto}://${location.host}/ws?token=${encodeURIComponent(token)}`)
      socket.onopen = () => {
        attempt = 0
        ping = window.setInterval(() => socket?.readyState === WebSocket.OPEN && socket.send('ping'), 25_000)
      }
      socket.onmessage = (e) => {
        const event = JSON.parse(e.data) as MessageEvent
        if (event.type === 'message') {
          queryClient.invalidateQueries({ queryKey: ['messages', event.conversationId] })
          queryClient.invalidateQueries({ queryKey: ['conversations'] })
          queryClient.invalidateQueries({ queryKey: ['notifications'] })
        }
      }
      socket.onclose = () => {
        window.clearInterval(ping)
        if (stopped) return
        attempt++
        const delay = Math.min(30_000, 1000 * 2 ** attempt)
        retry = window.setTimeout(() => { api.me().catch(() => {}).finally(connect) }, delay)
      }
    }
    connect()
    return () => {
      stopped = true
      window.clearInterval(ping)
      window.clearTimeout(retry)
      socket?.close()
    }
  }, [enabled, queryClient])
}
