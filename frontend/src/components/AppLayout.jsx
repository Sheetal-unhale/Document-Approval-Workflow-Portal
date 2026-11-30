import React, { useMemo, useState } from 'react';
import { Link as RouterLink, useLocation } from 'react-router-dom';
import {
  Alert,
  Box,
  Divider,
  Drawer,
  List,
  ListItemButton,
  ListItemText,
  Toolbar,
  Typography,
} from '@mui/material';
import { useAuth } from '../context/AuthContext';
import Navbar from './Navbar';

const DRAWER_WIDTH = 240;

function getNavItems(user) {
  if (!user) return [];
  if (user.mustChangePassword) {
    return [{ label: 'Change Password', to: '/change-password' }];
  }

  const roles = user.roles || [];
  const items = [];

  if (roles.includes('ADMIN')) {
    items.push(
      { label: 'Admin Dashboard', to: '/admin' },
      { label: 'Document Types & Workflows', to: '/admin#workflows' },
      { label: 'Approvers', to: '/admin#approvers' },
      { label: 'Recent Submissions', to: '/admin#submissions' }
    );
  }
  if (roles.includes('SUBMITTER')) {
    items.push(
      { label: 'Submitter Dashboard', to: '/submitter' },
      { label: 'My Documents', to: '/submitter#documents' }
    );
  }
  if (roles.includes('APPROVER')) {
    items.push({ label: 'Task Queue', to: '/approver' });
  }

  items.push({ label: 'Change Password', to: '/change-password' });
  return items;
}

export default function AppLayout({ children }) {
  const { user, isAuthenticated } = useAuth();
  const location = useLocation();
  const [mobileOpen, setMobileOpen] = useState(false);

  const isAuthPage = location.pathname === '/login' || location.pathname === '/signup';
  const showSidebar = isAuthenticated && !isAuthPage;

  const navItems = useMemo(() => getNavItems(user), [user]);

  const handleToggleMobile = () => {
    setMobileOpen((prev) => !prev);
  };

  const handleNavClick = (to) => {
    setMobileOpen(false);
    const hashIdx = to.indexOf('#');
    if (hashIdx !== -1) {
      const targetId = to.slice(hashIdx + 1);
      window.setTimeout(() => {
        const el = document.getElementById(targetId);
        if (el && typeof el.scrollIntoView === 'function') {
          el.scrollIntoView({ behavior: 'smooth', block: 'start' });
        }
      }, 0);
    }
  };

  const drawerContent = (
    <Box component="nav" aria-label="Primary navigation" sx={{ height: '100%' }}>
      <Toolbar />
      <Box sx={{ px: 2, py: 1.5 }}>
        <Typography variant="subtitle2" color="text.secondary" fontWeight={700}>
          Portal Navigation
        </Typography>
        <Typography variant="caption" color="text.secondary">
          {(user?.roles || []).join(', ')}
        </Typography>
      </Box>
      <Divider />
      {user?.mustChangePassword && (
        <Alert severity="warning" sx={{ m: 1.5, py: 0.5 }}>
          Password change required
        </Alert>
      )}
      <List>
        {navItems.map((item) => {
          const currentFull = `${location.pathname}${location.hash}`;
          const selected = item.to.includes('#')
            ? currentFull === item.to
            : location.pathname === item.to && !location.hash;

          return (
            <ListItemButton
              key={item.to}
              component={RouterLink}
              to={item.to}
              selected={selected}
              onClick={() => handleNavClick(item.to)}
            >
              <ListItemText primary={item.label} />
            </ListItemButton>
          );
        })}
      </List>
    </Box>
  );

  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', minHeight: '100vh', bgcolor: 'background.default' }}>
      <Navbar showMenuToggle={showSidebar} onMenuToggle={handleToggleMobile} />
      <Box sx={{ display: 'flex', flexGrow: 1 }}>
        {showSidebar && (
          <Box
            component="aside"
            sx={{ width: { md: DRAWER_WIDTH }, flexShrink: { md: 0 } }}
            aria-label="Sidebar navigation"
          >
            {/* Mobile collapsible drawer */}
            <Drawer
              variant="temporary"
              open={mobileOpen}
              onClose={() => setMobileOpen(false)}
              ModalProps={{ keepMounted: false }}
              sx={{
                display: { xs: 'block', md: 'none' },
                '& .MuiDrawer-paper': { boxSizing: 'border-box', width: DRAWER_WIDTH },
              }}
            >
              {drawerContent}
            </Drawer>

            {/* Desktop permanent drawer */}
            <Drawer
              variant="permanent"
              open
              sx={{
                display: { xs: 'none', md: 'block' },
                '& .MuiDrawer-paper': { boxSizing: 'border-box', width: DRAWER_WIDTH },
              }}
            >
              {drawerContent}
            </Drawer>
          </Box>
        )}

        <Box component="main" id="main-content" sx={{ flexGrow: 1, minWidth: 0 }}>
          {children}
        </Box>
      </Box>
    </Box>
  );
}
