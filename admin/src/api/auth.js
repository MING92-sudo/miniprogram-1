import http from './client'

export function login(phone, password) {
  return http.post('/auth/login', { phone, password, client: 'admin' })
}

export function logout() {
  return http.post('/auth/logout', {})
}

export function me() {
  return http.get('/auth/me')
}
