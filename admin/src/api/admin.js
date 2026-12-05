import http from './client'

export const dashboard = () => http.get('/admin/dashboard')

export const stats = (days) => http.get('/admin/stats', { params: { days } })

export const records = (params) => http.get('/admin/records', { params })

export const readiness = () => http.get('/admin/readiness')

export const fileGovernance = (olderThanDays = 30) =>
  http.get('/admin/files/governance', { params: { olderThanDays } })
