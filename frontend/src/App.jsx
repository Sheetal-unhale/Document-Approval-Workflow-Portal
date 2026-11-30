import React from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { AuthProvider, getRoleHomePath, useAuth } from './context/AuthContext';
import AppLayout from './components/AppLayout';
import ProtectedRoute from './components/ProtectedRoute';
import LoginPage from './pages/LoginPage';
import SignUpPage from './pages/SignUpPage';
import ChangePasswordPage from './pages/ChangePasswordPage';
import AdminDashboardPage from './pages/AdminDashboardPage';
import SubmitterDashboardPage from './pages/SubmitterDashboardPage';
import ApproverDashboardPage from './pages/ApproverDashboardPage';
import ApproverReviewPage from './pages/ApproverReviewPage';

function RootRedirect() {
  const { user, isAuthenticated, loading } = useAuth();
  if (loading) {
    return null;
  }
  return <Navigate to={isAuthenticated ? getRoleHomePath(user) : '/login'} replace />;
}

export function AppRoutes() {
  return (
    <AppLayout>
      <Routes>
        <Route path="/" element={<RootRedirect />} />
        <Route path="/login" element={<LoginPage />} />
        <Route path="/signup" element={<SignUpPage />} />
        <Route
          path="/change-password"
          element={
            <ProtectedRoute allowMustChangePassword>
              <ChangePasswordPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/submitter"
          element={
            <ProtectedRoute allowedRoles={['SUBMITTER']}>
              <SubmitterDashboardPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/approver"
          element={
            <ProtectedRoute allowedRoles={['APPROVER']}>
              <ApproverDashboardPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/approver/tasks/:taskId"
          element={
            <ProtectedRoute allowedRoles={['APPROVER']}>
              <ApproverReviewPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/admin"
          element={
            <ProtectedRoute allowedRoles={['ADMIN']}>
              <AdminDashboardPage />
            </ProtectedRoute>
          }
        />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </AppLayout>
  );
}

export default function App() {
  return (
    <BrowserRouter>
      <AuthProvider>
        <AppRoutes />
      </AuthProvider>
    </BrowserRouter>
  );
}
