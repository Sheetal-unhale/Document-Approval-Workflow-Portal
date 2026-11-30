import { describe, expect, it, vi, beforeEach } from 'vitest';
import axiosClient from './axiosClient';
import { clearAccessToken, getAccessToken, setAccessToken } from '../auth/tokenStorage';

describe('axiosClient 401 response interceptor', () => {
  beforeEach(() => {
    clearAccessToken();
  });

  it('preserves token and does not emit auth:unauthorized when /auth/change-password returns 401', async () => {
    setAccessToken('valid-session-jwt');
    const unauthorizedListener = vi.fn();
    window.addEventListener('auth:unauthorized', unauthorizedListener);

    try {
      await expect(
        axiosClient.post(
          '/auth/change-password',
          { currentPassword: 'WrongPassword1!', newPassword: 'NewPassword1!' },
          {
            adapter: async (config) => {
              throw {
                isAxiosError: true,
                config,
                response: {
                  status: 401,
                  data: { status: 401, message: 'Current password is incorrect' },
                },
              };
            },
          }
        )
      ).rejects.toMatchObject({
        response: { status: 401, data: { message: 'Current password is incorrect' } },
      });

      expect(getAccessToken()).toBe('valid-session-jwt');
      expect(unauthorizedListener).not.toHaveBeenCalled();
    } finally {
      window.removeEventListener('auth:unauthorized', unauthorizedListener);
    }
  });

  it('clears token and emits auth:unauthorized when non-auth endpoints return 401', async () => {
    setAccessToken('expired-session-jwt');
    const unauthorizedListener = vi.fn();
    window.addEventListener('auth:unauthorized', unauthorizedListener);

    try {
      await expect(
        axiosClient.get('/documents/my', {
          adapter: async (config) => {
            throw {
              isAxiosError: true,
              config,
              response: {
                status: 401,
                data: { status: 401, message: 'Token expired' },
              },
            };
          },
        })
      ).rejects.toBeDefined();

      expect(getAccessToken()).toBeNull();
      expect(unauthorizedListener).toHaveBeenCalledTimes(1);
    } finally {
      window.removeEventListener('auth:unauthorized', unauthorizedListener);
    }
  });
});
