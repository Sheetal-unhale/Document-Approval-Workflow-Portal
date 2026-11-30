import axios from 'axios';
import { API_BASE_URL } from '../config/env';
import { clearAccessToken, getAccessToken } from '../auth/tokenStorage';

const axiosClient = axios.create({
  baseURL: API_BASE_URL,
  withCredentials: true,
  headers: {
    'Content-Type': 'application/json',
    Accept: 'application/json',
  },
});

axiosClient.interceptors.request.use((config) => {
  const token = getAccessToken();
  if (token && config.headers && !config.headers.Authorization) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

axiosClient.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error?.response?.status === 401) {
      const requestUrl = String(error?.config?.url || '');
      const isAuthCredentialEndpoint =
        requestUrl.includes('/auth/login') ||
        requestUrl.includes('/auth/register') ||
        requestUrl.includes('/auth/signup') ||
        requestUrl.includes('/auth/change-password');
      const isProfileProbe = requestUrl.includes('/auth/me');

      if (!isAuthCredentialEndpoint) {
        clearAccessToken();
        if (!isProfileProbe && typeof window !== 'undefined') {
          window.dispatchEvent(new CustomEvent('auth:unauthorized'));
        }
      }
    }
    return Promise.reject(error);
  }
);

export function extractApiError(error, fallbackMessage = 'An unexpected error occurred') {
  const data = error?.response?.data;
  if (data) {
    return {
      status: data.status || error?.response?.status || 500,
      message: data.message || fallbackMessage,
      fieldErrors: data.fieldErrors || {},
    };
  }
  return {
    status: error?.response?.status || 0,
    message: error?.message || fallbackMessage,
    fieldErrors: {},
  };
}

export default axiosClient;
