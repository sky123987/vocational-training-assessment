import axios from 'axios'

const baseURL = import.meta.env.VITE_API_BASE
  || (import.meta.env.DEV ? 'http://127.0.0.1:8081/api' : '/api')

const api = axios.create({
  baseURL,
  timeout: 15000
})

api.interceptors.request.use((config) => {
  const token = localStorage.getItem('skillproof_token')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

api.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error.response && error.response.status
    if (status === 401) {
      const path = window.location.pathname
      const isAuthPage = path.startsWith('/login') || path.startsWith('/register')
      localStorage.removeItem('skillproof_token')
      localStorage.removeItem('skillproof_user')
      if (!isAuthPage) {
        const redirect = encodeURIComponent(window.location.pathname + window.location.search)
        window.location.href = `/login?redirect=${redirect}`
      }
    }
    return Promise.reject(error)
  }
)

export function errorMessage(error, fallback = '操作失败，请稍后再试') {
  if (error && error.response && error.response.data) {
    const data = error.response.data
    if (typeof data === 'string') return data
    if (data.message) return data.message
  }
  if (error && error.message) return error.message
  return fallback
}

export default api