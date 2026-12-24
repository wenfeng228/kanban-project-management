export interface ApiError {
  error: { code: string; message: string; details: Record<string, string> }
}

export interface CredentialsRequest {
  username: string
  password: string
}
export interface NameRequest {
  name: string
}
export interface CardCreateRequest {
  title: string
  description?: string | null
}
export interface CardPatchRequest {
  title?: string
  description?: string | null
}
export interface ListOrderRequest {
  listIds: number[]
}
export interface MoveRequest {
  targetListId: number
  targetPosition: number
}
export interface Owner {
  id: number
  username: string
  createdAt: string
}
export interface TokenResponse {
  token: string
  tokenType: 'Bearer'
  expiresAt: string
}
export interface Project {
  id: number
  name: string
  createdAt: string
  updatedAt: string
}
export interface Card {
  id: number
  listId: number
  title: string
  description: string | null
  position: number
  enteredAt?: string | null
  createdAt: string
  updatedAt: string
}
export interface BoardList {
  id: number
  boardId: number
  name: string
  position: number
  wipLimit?: number | null
  cards: Card[]
}
export interface Board {
  id: number
  projectId: number
  lists: BoardList[]
}
export interface MoveResult {
  sourceList: BoardList
  destinationList: BoardList
}
