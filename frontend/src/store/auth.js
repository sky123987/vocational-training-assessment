import { reactive, computed } from 'vue'
import api from '../api'

function readUser() {
  try {
    return JSON.parse(localStorage.getItem('skillproof_user') || 'null')
  } catch (e) {
    return null
  }
}

const state = reactive({
  token: localStorage.getItem('skillproof_token') || '',
  user: readUser(),
  initialized: false
})

function setAuth(token, user) {
  state.token = token
  state.user = user
  localStorage.setItem('skillproof_token', token)
  localStorage.setItem('skillproof_user', JSON.stringify(user))
}

function clear() {
  state.token = ''
  state.user = null
  state.initialized = false
  localStorage.removeItem('skillproof_token')
  localStorage.removeItem('skillproof_user')
}

async function login(username, password) {
  const { data } = await api.post('/auth/login', { username, password })
  setAuth(data.token, data.user)
  return data.user
}

async function register(payload) {
  const { data } = await api.post('/auth/register', payload)
  setAuth(data.token, data.user)
  return data.user
}

async function fetchMe() {
  if (!state.token) return null
  const { data } = await api.get('/auth/me')
  state.user = data
  localStorage.setItem('skillproof_user', JSON.stringify(data))
  return data
}

async function logout() {
  try {
    await api.post('/auth/logout')
  } catch (e) {
    // 无状态 JWT，忽略登出接口异常
  }
  clear()
}

export function useAuth() {
  return {
    state,
    isAuthenticated: computed(() => !!state.token),
    role: computed(() => (state.user ? state.user.role : '')),
    isTeacher: computed(() => state.user && (state.user.role === 'TEACHER' || state.user.role === 'ADMIN')),
    login,
    register,
    fetchMe,
    logout,
    setAuth,
    clear
  }
}