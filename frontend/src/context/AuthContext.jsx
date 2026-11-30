import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import axiosClient, { extractApiError } from '../api/axiosClient';
import { clearAccessToken, setAccessToken } from '../auth/tokenStorage';

const AuthContext = createContext(null);

export function getRoleHomePath(user) {
  if (user?.mustChangePassword) {
    return '/change-password';
  }
  const roles = user?.roles || [];
  if (roles.includes('ADMIN')) {
    return '/admin';
  }
  if (roles.includes('APPROVER')) {
    return '/approver';
  }
  return '/submitter';
}

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  const [loading, setLoading] = useState(true);
  const [authError, setAuthError] = useState(null);

  const refreshProfile = useCallback(async () => {
    try {
      const response = await axiosClient.get('/auth/me');
      setUser(response.data);
      return response.data;
    } catch {
      clearAccessToken();
      setUser(null);
      return null;
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    refreshProfile();
  }, [refreshProfile]);

  useEffect(() => {
    const handleUnauthorized = () => {
      clearAccessToken();
      setUser(null);
    };
    window.addEventListener('auth:unauthorized', handleUnauthorized);
    return () => {
      window.removeEventListener('auth:unauthorized', handleUnauthorized);
    };
  }, []);

  const login = useCallback(async (email, password) => {
    setAuthError(null);
    try {
      const response = await axiosClient.post('/auth/login', { email, password });
      const { accessToken, user: loggedInUser } = response.data;
      setAccessToken(accessToken);
      setUser(loggedInUser);
      return { ok: true, user: loggedInUser };
    } catch (err) {
      const parsed = extractApiError(err, 'Invalid email or password');
      setAuthError(parsed);
      return { ok: false, error: parsed };
    }
  }, []);

  const register = useCallback(async (fullName, email, password) => {
    setAuthError(null);
    try {
      const response = await axiosClient.post('/auth/register', {
        fullName,
        email,
        password,
      });
      const { accessToken, user: registeredUser } = response.data;
      setAccessToken(accessToken);
      setUser(registeredUser);
      return { ok: true, user: registeredUser };
    } catch (err) {
      const parsed = extractApiError(err, 'Registration failed');
      setAuthError(parsed);
      return { ok: false, error: parsed };
    }
  }, []);

  const changePassword = useCallback(async (currentPassword, newPassword) => {
    setAuthError(null);
    try {
      const response = await axiosClient.post('/auth/change-password', {
        currentPassword,
        newPassword,
      });
      setUser(response.data);
      return { ok: true, user: response.data };
    } catch (err) {
      const parsed = extractApiError(err, 'Failed to change password');
      setAuthError(parsed);
      return { ok: false, error: parsed };
    }
  }, []);

  const logout = useCallback(async () => {
    try {
      await axiosClient.post('/auth/logout');
    } catch {
      // Ignore logout network error; clear client auth state unconditionally
    } finally {
      clearAccessToken();
      setUser(null);
      setAuthError(null);
    }
  }, []);

  const hasRole = useCallback(
    (roleName) => Boolean(user?.roles?.includes(roleName)),
    [user]
  );

  const clearError = useCallback(() => setAuthError(null), []);

  const value = useMemo(
    () => ({
      user,
      loading,
      authError,
      isAuthenticated: Boolean(user),
      login,
      register,
      changePassword,
      logout,
      refreshProfile,
      hasRole,
      clearError,
    }),
    [user, loading, authError, login, register, changePassword, logout, refreshProfile, hasRole, clearError]
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return ctx;
}
