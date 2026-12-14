import { ref, watch } from 'vue'
import { fetchMe } from '../api/auth'
import { authState, hasPermission } from './auth'
import type { BookingInfo } from '../types'

type Notice = Pick<BookingInfo, 'id' | 'status' | 'version'>
type ListRefresh = Pick<BookingInfo, 'id' | 'version'> & { type: 'REFRESH' }

// Each live change and each new connection triggers a fresh, authorized list request.
export const bookingRevision = ref(0)

const notice = ref<Notice | null>(null)

export function dismissPendingBooking(id: number) {
  if (notice.value?.id === id && notice.value.status === 'PENDING') notice.value = null
}

export function useBookingEvents() {
  watch(
    [() => authState.token, () => authState.user?.id, () => hasPermission('booking:read')],
    ([token, userId, permitted], _, onCleanup) => {
      notice.value = null
      if (!token || !userId || !permitted) return

      let stopped = false
      let socket: WebSocket | undefined
      let retry: number | undefined
      let dismiss: number | undefined
      let delay = 1000
      const versions = new Map<number, number>()

      function reconnect() {
        if (stopped) return
        retry = window.setTimeout(async () => {
          try {
            // Reuse the HTTP client's single-flight token refresh on expiration.
            const me = await fetchMe()
            if (!stopped && me.id === userId && me.permissions.includes('booking:read')) connect()
          } catch {
            reconnect()
          }
        }, delay)
        delay = Math.min(delay * 2, 30000)
      }

      function connect() {
        if (stopped || !token) return
        const url = new URL('/api/v1/booking-events', window.location.href)
        url.protocol = location.protocol === 'https:' ? 'wss:' : 'ws:'
        socket = new WebSocket(url, ['labflow.v1', token])
        socket.onopen = () => {
          if (stopped) return
          delay = 1000
          bookingRevision.value++
        }
        socket.onmessage = ({ data }) => {
          if (stopped) return
          const change: Notice | ListRefresh = JSON.parse(data)
          if ((versions.get(change.id) ?? -1) >= change.version) return
          versions.set(change.id, change.version)
          bookingRevision.value++
          if ('type' in change) {
            if (notice.value?.id === change.id) notice.value = null
            return
          }
          notice.value = change
          window.clearTimeout(dismiss)
          dismiss = window.setTimeout(() => { notice.value = null }, 10000)
        }
        socket.onclose = reconnect
      }

      onCleanup(() => {
        stopped = true
        window.clearTimeout(retry)
        window.clearTimeout(dismiss)
        socket?.close()
      })
      connect()
    },
    { immediate: true },
  )
  return notice
}
