import axios, { type AxiosResponse } from 'axios'

export const VISITOR_TOKEN_STORAGE_KEY = 'cs_visitor_token'

const service = axios.create({
  baseURL: import.meta.env.VITE_GLOB_API_URL || '/api',
  timeout: 60000,
})

service.interceptors.request.use(
  (config) => {
    const visitorToken = window.localStorage.getItem(VISITOR_TOKEN_STORAGE_KEY) || ''
    if (visitorToken)
      config.headers['X-Visitor-Token'] = visitorToken
    return config
  },
  (error) => {
    return Promise.reject(error.response || error)
  },
)

service.interceptors.response.use(
  (response: AxiosResponse): AxiosResponse => {
    if (response.status === 200)
      return response
    throw new Error(response.status.toString())
  },
  (error) => {
    if (error?.response?.status === 401)
      window.localStorage.removeItem(VISITOR_TOKEN_STORAGE_KEY)
    return Promise.reject(error)
  },
)

export default service
