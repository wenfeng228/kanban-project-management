import type { ApiError } from './contracts'

export class ApiFailure extends Error {
  constructor(public status: number, public code: string, message: string) {
    super(message)
    this.name = 'ApiFailure'
  }
}

let onUnauthorized: ((token: string) => void) | undefined
export function setUnauthorizedHandler(handler: (token: string) => void) { onUnauthorized = handler }

export async function apiRequest<T>(method: string, path: string, body?: unknown, token?: string): Promise<T> {
  if (!path.startsWith('/') || path.startsWith('//')) throw new Error('API path must be relative')
  let response: Response
  try {
    response = await fetch(`/api${path}`, {
      method,
      headers: {
        ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      ...(body === undefined ? {} : { body: JSON.stringify(body) }),
    })
  } catch {
    throw new ApiFailure(0, 'NETWORK_ERROR', 'Could not reach the server')
  }
  if (response.status === 401 && token) onUnauthorized?.(token)
  if (response.status === 204) return undefined as T
  let payload: unknown
  try {
    payload = await response.json()
  } catch {
    if (response.ok) throw new ApiFailure(response.status, 'INVALID_RESPONSE', 'Invalid server response')
    throw new ApiFailure(response.status, 'SERVICE_UNAVAILABLE', 'Server is temporarily unavailable')
  }
  if (!response.ok) {
    const error = (payload as Partial<ApiError> | null)?.error
    throw new ApiFailure(response.status, error?.code ?? 'HTTP_ERROR',
      error?.message ?? 'Request failed')
  }
  return payload as T
}
