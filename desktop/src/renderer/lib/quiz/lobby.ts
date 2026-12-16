/**
 * Luật hiển thị và kiểm tra của lobby Quiz Room — bản desktop của `QuizRoomUi.java`.
 */
import type { QuizLobbyData, QuizLobbyPlayer } from '@shared/protocol'
import type { QuizNotice } from './types'
import { QUIZ_MAX_DURATION_MINUTES, QUIZ_MIN_DURATION_MINUTES, QUIZ_PIN_LENGTH } from './types'

export function connectedPlayerCount(
  members: ReadonlyArray<QuizLobbyPlayer> | null | undefined
): number {
  if (!members) return 0
  return members.filter((member) => member.playing && member.connected).length
}

/** Host chỉ bắt đầu được khi có ≥ 2 người chơi đang kết nối và không có lệnh đang chờ. */
export function canHostStart(lobby: QuizLobbyData | null, startPending: boolean): boolean {
  if (!lobby) return false
  if (!lobby.currentUserHost || startPending) return false
  return connectedPlayerCount(lobby.members) >= 2
}

/** Câu trạng thái dưới nút bắt đầu. */
export function lobbyStatusText(lobby: QuizLobbyData | null, startPending: boolean): string {
  if (!lobby) return ''
  if (startPending) return 'Đang bắt đầu phòng...'
  if (lobby.currentUserHost && connectedPlayerCount(lobby.members) < 2) {
    return 'Cần ít nhất 2 người chơi đang kết nối để bắt đầu.'
  }
  return lobby.currentUserHost ? 'Phòng đã sẵn sàng để bắt đầu.' : 'Đang chờ host bắt đầu...'
}

/* -------------------------------------------------------------------------- */
/* Kiểm tra dữ liệu form                                                       */
/* -------------------------------------------------------------------------- */

export function validatePin(rawPin: string): string | null {
  const pin = rawPin.trim()
  if (pin.length === 0) return 'Nhập mã PIN của phòng'
  if (!new RegExp(`^\\d{${QUIZ_PIN_LENGTH}}$`).test(pin)) {
    return `PIN phải gồm đúng ${QUIZ_PIN_LENGTH} chữ số.`
  }
  return null
}

/** Chỉ giữ chữ số và tối đa 6 ký tự (giống TextFormatter bên JavaFX). */
export function sanitizePinInput(value: string): string {
  return value.replace(/\D+/g, '').slice(0, QUIZ_PIN_LENGTH)
}

export function parseDurationMinutes(raw: string): number | null {
  const trimmed = raw.trim()
  if (!/^\d{1,2}$/.test(trimmed)) return null
  const minutes = Number(trimmed)
  if (!Number.isInteger(minutes)) return null
  if (minutes < QUIZ_MIN_DURATION_MINUTES || minutes > QUIZ_MAX_DURATION_MINUTES) return null
  return minutes
}

export interface CreateRoomInput {
  quizSetId: number | null
  durationMinutes: string
  hostPlays: boolean
}

export interface CreateRoomErrors {
  quizSet?: string
  durationMinutes?: string
}

export function validateCreateRoom(input: CreateRoomInput): CreateRoomErrors {
  const errors: CreateRoomErrors = {}
  if (input.quizSetId === null) errors.quizSet = 'Hãy chọn một bộ đề đã xuất bản.'
  if (parseDurationMinutes(input.durationMinutes) === null) {
    errors.durationMinutes = `Thời lượng phải từ ${QUIZ_MIN_DURATION_MINUTES} đến ${QUIZ_MAX_DURATION_MINUTES} phút.`
  }
  return errors
}

/** Lý do `QUIZ_ROOM_CANCEL` từ server → thông báo cho màn hình menu. */
export function cancelReasonNotice(reason: string, selfInitiated = false): QuizNotice {
  if (selfInitiated) {
    return {
      tone: 'info',
      title: 'Bạn đã hủy phòng',
      description: 'Phòng Quiz đã đóng với tất cả thành viên.'
    }
  }
  switch (reason.trim().toUpperCase()) {
    case 'HOST_CANCELLED':
      return {
        tone: 'warning',
        title: 'Chủ phòng đã hủy phòng',
        description: 'Phòng Quiz đã kết thúc với tất cả thành viên.'
      }
    case 'SERVER_STOPPED':
      return {
        tone: 'warning',
        title: 'Máy chủ đã dừng phòng',
        description: 'Phòng Quiz bị đóng từ phía máy chủ. Bạn có thể tạo phòng mới.'
      }
    default:
      return {
        tone: 'info',
        title: 'Phòng Quiz đã đóng',
        description: reason.trim().length > 0 ? reason : undefined
      }
  }
}
