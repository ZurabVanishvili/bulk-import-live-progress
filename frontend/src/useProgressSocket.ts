import { Client, type StompSubscription } from '@stomp/stompjs'
import { useEffect, useRef, useState } from 'react'
import { api, type ProgressMessage } from './api'

function subscribeJob(
  client: Client,
  jobId: string,
  subscriptions: Map<string, StompSubscription>,
  onMessage: (jobId: string, message: ProgressMessage) => void,
) {
  if (subscriptions.has(jobId)) return
  const subscription = client.subscribe(`/user/queue/imports/${jobId}`, (frame) => {
    onMessage(jobId, JSON.parse(frame.body) as ProgressMessage)
  })
  subscriptions.set(jobId, subscription)
}

export type SocketState = 'connecting' | 'live' | 'reconnecting'

/**
 * Keeps one STOMP connection open while logged in and a subscription per watched job.
 * stompjs reconnects automatically; after every (re)connect all subscriptions are re-created and
 * `onReconnect` lets the caller re-sync state that may have changed while offline.
 */
export function useProgressSocket(
  enabled: boolean,
  jobIds: string[],
  onProgress: (jobId: string, message: ProgressMessage) => void,
  onReconnect: () => void,
): SocketState {
  const [state, setState] = useState<SocketState>('connecting')
  const clientRef = useRef<Client | null>(null)
  const subscriptions = useRef(new Map<string, StompSubscription>())
  const wanted = useRef<string[]>(jobIds)
  const callbacks = useRef({ onProgress, onReconnect })

  useEffect(() => {
    callbacks.current = { onProgress, onReconnect }
  })

  const subscribe = (client: Client, jobId: string) =>
    subscribeJob(client, jobId, subscriptions.current, (id, message) => callbacks.current.onProgress(id, message))

  useEffect(() => {
    if (!enabled) return
    const scheme = window.location.protocol === 'https:' ? 'wss' : 'ws'
    const client = new Client({
      brokerURL: `${scheme}://${window.location.host}/ws`,
      reconnectDelay: 3000,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
      beforeConnect: async (c) => {
        const csrf = await api.stompCsrf()
        c.connectHeaders = { [csrf.headerName]: csrf.token }
      },
      onConnect: () => {
        subscriptions.current.clear()
        wanted.current.forEach((id) => subscribe(client, id))
        setState('live')
        callbacks.current.onReconnect()
      },
      onWebSocketClose: () => setState('reconnecting'),
      onStompError: (frame) => console.warn('STOMP error', frame.headers.message),
    })
    clientRef.current = client
    client.activate()
    const subs = subscriptions.current
    return () => {
      clientRef.current = null
      subs.clear()
      void client.deactivate()
    }
  }, [enabled])

  const key = [...jobIds].sort().join(',')
  useEffect(() => {
    wanted.current = jobIds
    const client = clientRef.current
    if (!client?.connected) return
    for (const [id, subscription] of subscriptions.current) {
      if (!jobIds.includes(id)) {
        subscription.unsubscribe()
        subscriptions.current.delete(id)
      }
    }
    jobIds.forEach((id) => subscribe(client, id))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key])

  return state
}
