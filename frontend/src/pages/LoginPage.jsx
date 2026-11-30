import React, { useState } from 'react';
import { Navigate, Link as RouterLink, useNavigate } from 'react-router-dom';
import {
  Alert,
  Box,
  Button,
  CircularProgress,
  Container,
  Link,
  Paper,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { getRoleHomePath, useAuth } from '../context/AuthContext';

export default function LoginPage() {
  const { user, loading, isAuthenticated, login, authError, clearError } = useAuth();
  const navigate = useNavigate();

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [localError, setLocalError] = useState('');

  if (!loading && isAuthenticated) {
    return <Navigate to={getRoleHomePath(user)} replace />;
  }

  const handleSubmit = async (e) => {
    e.preventDefault();
    clearError();
    setLocalError('');

    if (!email.trim() || !password) {
      setLocalError('Email and password are required');
      return;
    }

    setSubmitting(true);
    try {
      const result = await login(email.trim(), password);
      if (result.ok) {
        navigate(getRoleHomePath(result.user), { replace: true });
      }
    } finally {
      setSubmitting(false);
    }
  };

  const errorMessage = localError || authError?.message;

  return (
    <Container maxWidth="xs" sx={{ py: 6 }}>
      <Paper elevation={2} sx={{ p: 4 }}>
        <Typography variant="h5" component="h1" gutterBottom fontWeight={600}>
          Sign In
        </Typography>
        <Typography variant="body2" color="text.secondary" sx={{ mb: 3 }}>
          Log in as a Submitter, Approver, or Administrator.
        </Typography>

        {errorMessage && (
          <Alert severity="error" sx={{ mb: 2 }} aria-live="polite">
            {errorMessage}
          </Alert>
        )}

        <Box component="form" onSubmit={handleSubmit} noValidate>
          <Stack spacing={2.5}>
            <TextField
              label="Email Address"
              type="email"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              required
              fullWidth
              autoComplete="email"
              error={Boolean(authError?.fieldErrors?.email)}
              helperText={authError?.fieldErrors?.email}
            />
            <TextField
              label="Password"
              type="password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              required
              fullWidth
              autoComplete="current-password"
              error={Boolean(authError?.fieldErrors?.password)}
              helperText={authError?.fieldErrors?.password}
            />
            <Button
              type="submit"
              variant="contained"
              size="large"
              disabled={submitting}
              fullWidth
            >
              {submitting ? <CircularProgress size={22} color="inherit" /> : 'Sign In'}
            </Button>
          </Stack>
        </Box>

        <Box sx={{ mt: 3, textAlign: 'center' }}>
          <Typography variant="body2" color="text.secondary">
            Need a Submitter account?{' '}
            <Link component={RouterLink} to="/signup" underline="hover">
              Create an account
            </Link>
          </Typography>
        </Box>
      </Paper>
    </Container>
  );
}
