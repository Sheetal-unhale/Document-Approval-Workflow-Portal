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

const PASSWORD_POLICY_REGEX = /^(?=.*[a-z])(?=.*[A-Z])(?=.*\d).{8,100}$/;

export default function SignUpPage() {
  const { user, loading, isAuthenticated, register, authError, clearError } = useAuth();
  const navigate = useNavigate();

  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [localError, setLocalError] = useState('');

  if (!loading && isAuthenticated) {
    return <Navigate to={getRoleHomePath(user)} replace />;
  }

  const handleSubmit = async (e) => {
    e.preventDefault();
    clearError();
    setLocalError('');

    if (!fullName.trim() || !email.trim() || !password) {
      setLocalError('Full name, email, and password are required');
      return;
    }

    if (!PASSWORD_POLICY_REGEX.test(password)) {
      setLocalError(
        'Password must be at least 8 characters and include uppercase, lowercase, and a digit'
      );
      return;
    }

    if (password !== confirmPassword) {
      setLocalError('Passwords do not match');
      return;
    }

    setSubmitting(true);
    try {
      const result = await register(fullName.trim(), email.trim(), password);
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
          Create Submitter Account
        </Typography>
        <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
          Public registration creates a <strong>SUBMITTER</strong> account for uploading and tracking
          documents. Approver accounts are provisioned by an Administrator.
        </Typography>

        {errorMessage && (
          <Alert severity="error" sx={{ mb: 2 }} aria-live="polite">
            {errorMessage}
          </Alert>
        )}

        <Box component="form" onSubmit={handleSubmit} noValidate>
          <Stack spacing={2}>
            <TextField
              label="Full Name"
              value={fullName}
              onChange={(e) => setFullName(e.target.value)}
              required
              fullWidth
              autoComplete="name"
              error={Boolean(authError?.fieldErrors?.fullName)}
              helperText={authError?.fieldErrors?.fullName}
            />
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
              autoComplete="new-password"
              error={Boolean(authError?.fieldErrors?.password)}
              helperText={
                authError?.fieldErrors?.password ||
                'At least 8 characters with uppercase, lowercase, and a number'
              }
            />
            <TextField
              label="Confirm Password"
              type="password"
              value={confirmPassword}
              onChange={(e) => setConfirmPassword(e.target.value)}
              required
              fullWidth
              autoComplete="new-password"
            />
            <Button
              type="submit"
              variant="contained"
              size="large"
              disabled={submitting}
              fullWidth
            >
              {submitting ? <CircularProgress size={22} color="inherit" /> : 'Register as Submitter'}
            </Button>
          </Stack>
        </Box>

        <Box sx={{ mt: 3, textAlign: 'center' }}>
          <Typography variant="body2" color="text.secondary">
            Already have an account?{' '}
            <Link component={RouterLink} to="/login" underline="hover">
              Sign in
            </Link>
          </Typography>
        </Box>
      </Paper>
    </Container>
  );
}
