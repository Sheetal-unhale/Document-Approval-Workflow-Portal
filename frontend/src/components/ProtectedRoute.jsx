import React from 'react';
import { Navigate, useLocation, Link as RouterLink } from 'react-router-dom';
import {
  Alert,
  Box,
  Button,
  CircularProgress,
  Container,
  Paper,
  Typography,
} from '@mui/material';
import { getRoleHomePath, useAuth } from '../context/AuthContext';

export default function ProtectedRoute({
  allowedRoles,
  allowMustChangePassword = false,
  children,
}) {
  const { user, loading, isAuthenticated } = useAuth();
  const location = useLocation();

  if (loading) {
    return (
      <Box
        sx={{ display: 'flex', justifyContent: 'center', alignItems: 'center', minHeight: '60vh' }}
        data-testid="auth-loading"
      >
        <CircularProgress />
      </Box>
    );
  }

  if (!isAuthenticated) {
    return <Navigate to="/login" state={{ from: location }} replace />;
  }

  if (user?.mustChangePassword && !allowMustChangePassword) {
    return <Navigate to="/change-password" replace />;
  }

  if (allowedRoles && allowedRoles.length > 0) {
    const userRoles = user?.roles || [];
    const permitted = allowedRoles.some((role) => userRoles.includes(role));
    if (!permitted) {
      return (
        <Container maxWidth="sm" sx={{ py: 6 }}>
          <Paper sx={{ p: 4 }}>
            <Alert severity="error" sx={{ mb: 2 }}>
              Access Denied (403)
            </Alert>
            <Typography variant="body1" sx={{ mb: 3 }}>
              Your account role ({userRoles.join(', ') || 'NONE'}) is not permitted to access this
              section.
            </Typography>
            <Button
              variant="contained"
              component={RouterLink}
              to={getRoleHomePath(user)}
            >
              Return to My Dashboard
            </Button>
          </Paper>
        </Container>
      );
    }
  }

  return children;
}
