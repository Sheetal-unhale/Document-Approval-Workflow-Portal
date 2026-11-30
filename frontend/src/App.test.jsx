import React from 'react';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import axiosClient from './api/axiosClient';
import { AppRoutes } from './App';
import { AuthProvider } from './context/AuthContext';
import { clearAccessToken } from './auth/tokenStorage';

vi.mock('./api/axiosClient', async () => {
  const actual = await vi.importActual('./api/axiosClient');
  return {
    ...actual,
    default: {
      get: vi.fn(),
      post: vi.fn(),
      put: vi.fn(),
      patch: vi.fn(),
    },
  };
});

const defaultDashboardPayload = {
  totalSubmitters: 3,
  activeApprovers: 4,
  totalDocuments: 5,
  pendingDocuments: 2,
  approvedDocuments: 2,
  rejectedDocuments: 1,
  recentSubmissions: [
    {
      id: 101,
      title: 'Q4 AWS Infrastructure Invoice',
      documentTypeCode: 'INVOICE',
      submittedByFullName: 'Alice Submitter',
      submittedByEmail: 'alice@approval.com',
      status: 'IN_REVIEW',
    },
  ],
};

const defaultApproversPayload = [
  {
    id: 21,
    fullName: 'Invoice Reviewer',
    email: 'invoice.reviewer@approval.com',
    active: true,
    mustChangePassword: true,
    roles: ['APPROVER'],
    assignedWorkflowRoles: ['INVOICE (Step 1)'],
  },
  {
    id: 22,
    fullName: 'Invoice Manager',
    email: 'invoice.manager@approval.com',
    active: true,
    mustChangePassword: false,
    roles: ['APPROVER'],
    assignedWorkflowRoles: ['INVOICE (Step 2)'],
  },
  {
    id: 23,
    fullName: 'Inactive Approver',
    email: 'inactive.approver@approval.com',
    active: false,
    mustChangePassword: false,
    roles: ['APPROVER'],
    assignedWorkflowRoles: [],
  },
];

const defaultDocumentTypesPayload = [
  {
    id: 1,
    code: 'INVOICE',
    name: 'Invoice',
    description: 'Vendor invoice',
    active: true,
    workflowComplete: true,
    steps: [
      {
        id: 101,
        stepOrder: 1,
        approverId: 21,
        approverFullName: 'Invoice Reviewer',
        approverEmail: 'invoice.reviewer@approval.com',
        active: true,
      },
      {
        id: 102,
        stepOrder: 2,
        approverId: 22,
        approverFullName: 'Invoice Manager',
        approverEmail: 'invoice.manager@approval.com',
        active: true,
      },
    ],
  },
  {
    id: 2,
    code: 'PURCHASE_REQUEST',
    name: 'Purchase Request',
    description: 'Internal purchase request',
    active: true,
    workflowComplete: false,
    steps: [],
  },
];

function renderWithRouter(initialEntries = ['/']) {
  return render(
    <MemoryRouter initialEntries={initialEntries}>
      <AuthProvider>
        <AppRoutes />
      </AuthProvider>
    </MemoryRouter>
  );
}

describe('Frontend Authentication, Protected Routing & Admin Dashboard', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    clearAccessToken();
  });

  it('redirects unauthenticated user from protected route to login page', async () => {
    axiosClient.get.mockRejectedValueOnce({ response: { status: 401 } });

    renderWithRouter(['/submitter']);

    expect(await screen.findByRole('heading', { name: /Sign In/i })).toBeInTheDocument();
  });

  it('displays server error alert when login fails with invalid credentials', async () => {
    axiosClient.get.mockRejectedValueOnce({ response: { status: 401 } });
    axiosClient.post.mockRejectedValueOnce({
      response: {
        status: 401,
        data: {
          status: 401,
          error: 'UNAUTHORIZED',
          message: 'Invalid email or password',
        },
      },
    });

    renderWithRouter(['/login']);
    expect(await screen.findByRole('heading', { name: /Sign In/i })).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText(/Email Address/i), {
      target: { value: 'wrong@approval.local' },
    });
    fireEvent.change(screen.getByLabelText(/Password/i), {
      target: { value: 'WrongPass123' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Sign In/i }));

    expect(await screen.findByText(/Invalid email or password/i)).toBeInTheDocument();
  });

  it('logs in ADMIN user, renders Admin Dashboard metrics & approvers, and logs out', async () => {
    axiosClient.get.mockImplementation((url) => {
      if (url === '/auth/me') {
        return Promise.reject({ response: { status: 401 } });
      }
      if (url === '/admin/dashboard') {
        return Promise.resolve({ data: defaultDashboardPayload });
      }
      if (url === '/admin/approvers') {
        return Promise.resolve({ data: defaultApproversPayload });
      }
      if (url === '/admin/document-types') {
        return Promise.resolve({ data: defaultDocumentTypesPayload });
      }
      if (url === '/admin/document-types/2/workflow') {
        return Promise.resolve({
          data: {
            documentTypeId: 2,
            documentTypeCode: 'PURCHASE_REQUEST',
            documentTypeName: 'Purchase Request',
            active: true,
            steps: [],
          },
        });
      }
      return Promise.resolve({ data: {} });
    });

    axiosClient.post.mockResolvedValueOnce({
      data: {
        accessToken: 'jwt-admin-token',
        tokenType: 'Bearer',
        expiresInMs: 86400000,
        user: {
          id: 1,
          fullName: 'System Admin',
          email: 'admin@approval.local',
          roles: ['ADMIN'],
          mustChangePassword: false,
        },
      },
    });

    renderWithRouter(['/login']);
    expect(await screen.findByRole('heading', { name: /Sign In/i })).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText(/Email Address/i), {
      target: { value: 'admin@approval.local' },
    });
    fireEvent.change(screen.getByLabelText(/Password/i), {
      target: { value: 'AdminStrong123!' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Sign In/i }));

    expect(
      await screen.findByRole('heading', { name: /Administrator Console/i })
    ).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /Admin Dashboard/i })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /Document Types & Workflows/i })).toBeInTheDocument();

    expect(await screen.findByTestId('metric-total-submitters')).toHaveTextContent('3');
    expect(screen.getByTestId('metric-active-approvers')).toHaveTextContent('4');
    expect(screen.getByTestId('metric-total-documents')).toHaveTextContent('5');
    expect(screen.getByTestId('metric-pending-documents')).toHaveTextContent('2');
    expect(screen.getByTestId('metric-approved-documents')).toHaveTextContent('2');
    expect(screen.getByTestId('metric-rejected-documents')).toHaveTextContent('1');

    expect(screen.getAllByText('invoice.reviewer@approval.com').length).toBeGreaterThan(0);
    expect(screen.getByText('INVOICE (Step 1)')).toBeInTheDocument();
    expect(screen.getByText('Q4 AWS Infrastructure Invoice')).toBeInTheDocument();

    // Logout
    axiosClient.post.mockResolvedValueOnce({ data: { message: 'Logged out successfully' } });
    fireEvent.click(screen.getByRole('button', { name: /Logout/i }));

    await waitFor(() => {
      expect(screen.getByRole('heading', { name: /Sign In/i })).toBeInTheDocument();
    });
  });

  it('allows ADMIN to create, edit, reset password, and deactivate an approver', async () => {
    axiosClient.get.mockImplementation((url) => {
      if (url === '/auth/me') {
        return Promise.resolve({
          data: {
            id: 1,
            fullName: 'System Admin',
            email: 'admin@approval.local',
            roles: ['ADMIN'],
            mustChangePassword: false,
          },
        });
      }
      if (url === '/admin/dashboard') {
        return Promise.resolve({ data: defaultDashboardPayload });
      }
      if (url === '/admin/approvers') {
        return Promise.resolve({ data: defaultApproversPayload });
      }
      if (url === '/admin/document-types') {
        return Promise.resolve({ data: defaultDocumentTypesPayload });
      }
      if (url === '/admin/document-types/2/workflow') {
        return Promise.resolve({
          data: {
            documentTypeId: 2,
            documentTypeCode: 'PURCHASE_REQUEST',
            documentTypeName: 'Purchase Request',
            active: true,
            steps: [],
          },
        });
      }
      return Promise.resolve({ data: {} });
    });

    axiosClient.post.mockResolvedValue({ data: defaultApproversPayload[0] });
    axiosClient.put.mockResolvedValue({ data: defaultApproversPayload[0] });
    axiosClient.patch.mockResolvedValue({ data: { ...defaultApproversPayload[0], active: false } });

    renderWithRouter(['/admin']);

    const reviewerMatches = await screen.findAllByText('invoice.reviewer@approval.com');
    expect(reviewerMatches.length).toBeGreaterThan(0);

    // 1. Open Create Approver Modal & submit
    fireEvent.click(screen.getByRole('button', { name: /Create Approver/i }));
    expect(await screen.findByText(/Create Approver Account/i)).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText(/Approver Full Name/i), {
      target: { value: 'Purchase Reviewer' },
    });
    fireEvent.change(screen.getByLabelText(/Approver Email/i), {
      target: { value: 'purchase.reviewer@approval.com' },
    });
    fireEvent.change(screen.getByLabelText(/Initial Temporary Password/i), {
      target: { value: 'TempApprover123!' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Create Account/i }));

    await waitFor(() => {
      expect(axiosClient.post).toHaveBeenCalledWith('/admin/approvers', {
        fullName: 'Purchase Reviewer',
        email: 'purchase.reviewer@approval.com',
        password: 'TempApprover123!',
        mustChangePassword: true,
      });
    });

    // 2. Open Edit Approver Modal & submit
    const editButtons = await screen.findAllByRole('button', { name: /^Edit$/i });
    fireEvent.click(editButtons[0]);
    expect(await screen.findByText(/Edit Approver Profile/i)).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText(/^Full Name/i), {
      target: { value: 'Updated Invoice Reviewer' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Save Changes/i }));

    await waitFor(() => {
      expect(axiosClient.put).toHaveBeenCalledWith('/admin/approvers/21', {
        fullName: 'Updated Invoice Reviewer',
        email: 'invoice.reviewer@approval.com',
      });
    });

    // 3. Open Reset Password Modal & submit
    const resetButtons = await screen.findAllByRole('button', { name: /Reset Password/i });
    fireEvent.click(resetButtons[0]);
    expect(await screen.findByText(/Reset Approver Password/i)).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText(/New Temporary Password/i), {
      target: { value: 'ResetTemp789!' },
    });
    fireEvent.click(screen.getAllByRole('button', { name: /Reset Password/i }).slice(-1)[0]);

    await waitFor(() => {
      expect(axiosClient.post).toHaveBeenCalledWith('/admin/approvers/21/reset-password', {
        newTemporaryPassword: 'ResetTemp789!',
      });
    });

    // 4. Open Deactivate Confirmation Modal & confirm
    const deactivateButtons = await screen.findAllByRole('button', { name: /^Deactivate$/i });
    fireEvent.click(deactivateButtons[0]);
    expect(await screen.findByText(/Deactivate Approver Account\?/i)).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Confirm/i }));

    await waitFor(() => {
      expect(axiosClient.patch).toHaveBeenCalledWith('/admin/approvers/21/status', {
        active: false,
      });
    });
  }, 15000);

  it('registers a new SUBMITTER user on /signup and redirects to /submitter', async () => {
    axiosClient.get.mockImplementation((url) => {
      if (url === '/auth/me') {
        return Promise.reject({ response: { status: 401 } });
      }
      if (url === '/documents/my/dashboard') {
        return Promise.resolve({
          data: {
            totalSubmissions: 0,
            pendingDocuments: 0,
            approvedDocuments: 0,
            rejectedDocuments: 0,
            recentDocuments: [],
          },
        });
      }
      if (url.startsWith('/documents/my')) {
        return Promise.resolve({ data: { content: [] } });
      }
      if (url === '/document-types/active') {
        return Promise.resolve({
          data: [
            { id: 1, code: 'INVOICE', name: 'Invoice', active: true },
            { id: 2, code: 'PURCHASE_REQUEST', name: 'Purchase Request', active: true },
          ],
        });
      }
      return Promise.resolve({ data: {} });
    });

    axiosClient.post.mockResolvedValueOnce({
      data: {
        accessToken: 'jwt-submitter-token',
        tokenType: 'Bearer',
        expiresInMs: 86400000,
        user: {
          id: 10,
          fullName: 'Alice Submitter',
          email: 'alice@approval.local',
          roles: ['SUBMITTER'],
          mustChangePassword: false,
        },
      },
    });

    renderWithRouter(['/signup']);
    expect(
      await screen.findByRole('heading', { name: /Create Submitter Account/i })
    ).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText(/Full Name/i), {
      target: { value: 'Alice Submitter' },
    });
    fireEvent.change(screen.getByLabelText(/Email Address/i), {
      target: { value: 'alice@approval.local' },
    });
    fireEvent.change(screen.getByLabelText(/^Password/i), {
      target: { value: 'Submitter123!' },
    });
    fireEvent.change(screen.getByLabelText(/Confirm Password/i), {
      target: { value: 'Submitter123!' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Register as Submitter/i }));

    expect(
      await screen.findByRole('heading', { name: /Submitter Workspace/i })
    ).toBeInTheDocument();
  });

  it('blocks SUBMITTER from viewing /admin route in ProtectedRoute', async () => {
    axiosClient.get.mockResolvedValueOnce({
      data: {
        id: 10,
        fullName: 'Alice Submitter',
        email: 'alice@approval.local',
        roles: ['SUBMITTER'],
        mustChangePassword: false,
      },
    });

    renderWithRouter(['/admin']);

    expect(await screen.findByText(/Access Denied \(403\)/i)).toBeInTheDocument();
  });

  it('allows ADMIN to create/deactivate document types and configure distinct Level 1 & Level 2 approvers', async () => {
    axiosClient.get.mockImplementation((url) => {
      if (url === '/auth/me') {
        return Promise.resolve({
          data: {
            id: 1,
            fullName: 'System Admin',
            email: 'admin@approval.local',
            roles: ['ADMIN'],
            mustChangePassword: false,
          },
        });
      }
      if (url === '/admin/dashboard') {
        return Promise.resolve({ data: defaultDashboardPayload });
      }
      if (url === '/admin/approvers') {
        return Promise.resolve({ data: defaultApproversPayload });
      }
      if (url === '/admin/document-types') {
        return Promise.resolve({ data: defaultDocumentTypesPayload });
      }
      if (url === '/admin/document-types/1/workflow') {
        return Promise.resolve({
          data: {
            documentTypeId: 1,
            documentTypeCode: 'INVOICE',
            documentTypeName: 'Invoice',
            active: true,
            steps: defaultDocumentTypesPayload[0].steps,
          },
        });
      }
      return Promise.resolve({ data: {} });
    });

    axiosClient.post.mockResolvedValue({ data: {} });
    axiosClient.put.mockResolvedValue({ data: {} });

    renderWithRouter(['/admin']);

    expect(
      await screen.findByText(/Document Types & Sequential Approval Workflows/i)
    ).toBeInTheDocument();
    expect(screen.getByText('Purchase Request')).toBeInTheDocument();

    // 1. Add Document Type
    fireEvent.click(screen.getByRole('button', { name: /Add Document Type/i }));
    expect(await screen.findByText(/Create Document Type/i)).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText(/Document Type Code/i), {
      target: { value: 'expense_report' },
    });
    fireEvent.change(screen.getByLabelText(/Display Name/i), {
      target: { value: 'Expense Report' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Save Document Type/i }));

    await waitFor(() => {
      expect(axiosClient.post).toHaveBeenCalledWith('/admin/document-types', {
        code: 'EXPENSE_REPORT',
        name: 'Expense Report',
        description: null,
        active: true,
      });
    });

    // 2. Configure Workflow on INVOICE (pre-loaded with 21 & 22) -> Save Workflow
    const configButtons = await screen.findAllByRole('button', { name: /Configure Workflow/i });
    fireEvent.click(configButtons[0]);
    expect(await screen.findByText(/Configure Workflow: Invoice/i)).toBeInTheDocument();

    await waitFor(() => {
      expect(axiosClient.get).toHaveBeenCalledWith('/admin/document-types/1/workflow');
    });

    const saveWfBtn = await screen.findByRole('button', { name: /Save Workflow/i });
    await waitFor(() => expect(saveWfBtn).not.toBeDisabled());
    fireEvent.click(saveWfBtn);

    await waitFor(() => {
      expect(axiosClient.put).toHaveBeenCalledWith('/admin/document-types/1/workflow', {
        approver1Id: 21,
        approver2Id: 22,
      });
    });

    // 3. Deactivate Document Type
    const deactivateTypeBtns = await screen.findAllByRole('button', { name: /Deactivate Type/i });
    fireEvent.click(deactivateTypeBtns[0]);
    expect(await screen.findByText(/Deactivate Document Type\?/i)).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Confirm Type Status/i }));

    await waitFor(() => {
      expect(axiosClient.put).toHaveBeenCalledWith('/admin/document-types/1', {
        name: 'Invoice',
        description: 'Vendor invoice',
        active: false,
      });
    });
  });

  it('renders Submitter Dashboard metrics, validates file extensions, uploads PDF with progress, and opens details modal', async () => {
    const sampleDoc = {
      id: 501,
      title: 'November Server Invoice',
      description: 'Cloud compute hosting',
      documentTypeCode: 'INVOICE',
      documentTypeName: 'Invoice',
      submittedById: 10,
      submittedByFullName: 'Alice Submitter',
      submittedByEmail: 'alice@approval.local',
      originalFilename: 'server-invoice.pdf',
      mimeType: 'application/pdf',
      fileSize: 24576,
      status: 'PENDING',
      approvalRequests: [
        {
          id: 901,
          stepOrder: 1,
          approverFullName: 'Invoice Reviewer',
          approverEmail: 'invoice.reviewer@approval.com',
          status: 'PENDING',
          comments: null,
        },
        {
          id: 902,
          stepOrder: 2,
          approverFullName: 'Invoice Manager',
          approverEmail: 'invoice.manager@approval.com',
          status: 'WAITING',
          comments: null,
        },
      ],
      history: [
        {
          id: 701,
          action: 'SUBMITTED',
          actionByFullName: 'Alice Submitter',
          actionByEmail: 'alice@approval.local',
          comments: 'Document submitted for approval',
        },
      ],
    };

    axiosClient.get.mockImplementation((url) => {
      if (url === '/auth/me') {
        return Promise.resolve({
          data: {
            id: 10,
            fullName: 'Alice Submitter',
            email: 'alice@approval.local',
            roles: ['SUBMITTER'],
            mustChangePassword: false,
          },
        });
      }
      if (url === '/documents/my/dashboard') {
        return Promise.resolve({
          data: {
            totalSubmissions: 1,
            pendingDocuments: 1,
            approvedDocuments: 0,
            rejectedDocuments: 0,
            recentDocuments: [sampleDoc],
          },
        });
      }
      if (url.startsWith('/documents/my')) {
        return Promise.resolve({ data: { content: [sampleDoc] } });
      }
      if (url === '/document-types/active') {
        return Promise.resolve({
          data: [
            { id: 1, code: 'INVOICE', name: 'Invoice', active: true },
            { id: 2, code: 'PURCHASE_REQUEST', name: 'Purchase Request', active: true },
          ],
        });
      }
      if (url === '/documents/501') {
        return Promise.resolve({ data: sampleDoc });
      }
      return Promise.resolve({ data: {} });
    });

    axiosClient.post.mockImplementation((url, body, config) => {
      if (url === '/documents') {
        config?.onUploadProgress?.({ loaded: 50, total: 100 });
        config?.onUploadProgress?.({ loaded: 100, total: 100 });
        return Promise.resolve({ data: sampleDoc });
      }
      return Promise.resolve({ data: {} });
    });

    renderWithRouter(['/submitter']);

    expect(await screen.findByTestId('submitter-total-submissions')).toHaveTextContent('1');
    expect(screen.getByRole('link', { name: /Submitter Dashboard/i })).toBeInTheDocument();
    expect(screen.getByTestId('submitter-pending-documents')).toHaveTextContent('1');
    expect(screen.getByText('November Server Invoice')).toBeInTheDocument();

    // 1. Open Document Details modal and inspect sequential steps & history
    fireEvent.click(screen.getByRole('button', { name: /View Details/i }));
    expect(
      await screen.findByText(/Document Details & Approval Progress/i)
    ).toBeInTheDocument();
    expect(
      await screen.findByText(/Level 1: Invoice Reviewer \(invoice.reviewer@approval.com\)/i)
    ).toBeInTheDocument();
    expect(
      screen.getByText(/Level 2: Invoice Manager \(invoice.manager@approval.com\)/i)
    ).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /^Close$/i }));

    // 2. Open Submit Document modal, test invalid file extension (.exe) then upload valid PDF
    const submitBtn = await screen.findByRole('button', { name: /^Submit Document$/i });
    fireEvent.click(submitBtn);
    expect(
      await screen.findByText(/Submit Document for Approval/i)
    ).toBeInTheDocument();

    const fileInput = screen.getByTestId('document-file-input');
    const badFile = new File(['bad'], 'script.exe', { type: 'application/octet-stream' });
    fireEvent.change(fileInput, { target: { files: [badFile] } });
    expect(
      await screen.findByText(/Only PDF \(\.pdf\) and Word \(\.docx\) files are allowed/i)
    ).toBeInTheDocument();

    const validPdf = new File(['%PDF-1.4 sample'], 'q4-invoice.pdf', {
      type: 'application/pdf',
    });
    fireEvent.change(fileInput, { target: { files: [validPdf] } });
    fireEvent.change(screen.getByLabelText(/Document Title/i), {
      target: { value: 'Q4 Consulting Invoice' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Upload & Submit/i }));

    await waitFor(() => {
      expect(axiosClient.post).toHaveBeenCalledWith(
        '/documents',
        expect.any(FormData),
        expect.objectContaining({
          headers: { 'Content-Type': 'multipart/form-data' },
        })
      );
    });
  });

  it('renders Approver Dashboard cards & columns, navigates to Document Review page, enforces reject comment, and calls backend approve/reject APIs', async () => {
    const pendingTaskItem = {
      id: 801,
      documentId: 601,
      documentTitle: 'Enterprise Firewall Purchase Request',
      documentTypeCode: 'PURCHASE_REQUEST',
      documentTypeName: 'Purchase Request',
      documentStatus: 'IN_REVIEW',
      documentSubmittedAt: '2026-11-30T08:00:00Z',
      submittedById: 10,
      submittedByFullName: 'Alice Submitter',
      submittedByEmail: 'alice@approval.local',
      approverId: 24,
      approverFullName: 'Purchase Manager',
      approverEmail: 'purchase.manager@approval.com',
      stepOrder: 2,
      status: 'PENDING',
      comments: null,
    };

    const completedHistoryItem = {
      id: 800,
      documentId: 600,
      documentTitle: 'Previous Approved Invoice',
      documentTypeCode: 'INVOICE',
      documentTypeName: 'Invoice',
      documentStatus: 'APPROVED',
      documentSubmittedAt: '2026-11-29T10:00:00Z',
      submittedById: 10,
      submittedByFullName: 'Alice Submitter',
      submittedByEmail: 'alice@approval.local',
      approverId: 24,
      approverFullName: 'Purchase Manager',
      approverEmail: 'purchase.manager@approval.com',
      stepOrder: 2,
      status: 'APPROVED',
      comments: 'Approved earlier',
    };

    const taskDetailPayload = {
      id: 801,
      stepOrder: 2,
      status: 'PENDING',
      assignedAt: '2026-11-30T08:15:00Z',
      actionAt: null,
      comments: null,
      approverId: 24,
      approverFullName: 'Purchase Manager',
      approverEmail: 'purchase.manager@approval.com',
      document: {
        id: 601,
        title: 'Enterprise Firewall Purchase Request',
        description: 'Hardware appliances for primary data center',
        documentTypeCode: 'PURCHASE_REQUEST',
        documentTypeName: 'Purchase Request',
        submittedById: 10,
        submittedByFullName: 'Alice Submitter',
        submittedByEmail: 'alice@approval.local',
        originalFilename: 'firewall-pr.pdf',
        mimeType: 'application/pdf',
        fileSize: 51200,
        status: 'IN_REVIEW',
        submittedAt: '2026-11-30T08:00:00Z',
        approvalRequests: [
          {
            id: 799,
            stepOrder: 1,
            approverFullName: 'Purchase Reviewer',
            approverEmail: 'purchase.reviewer@approval.com',
            status: 'APPROVED',
            comments: 'Level 1 technical specs verified',
            actionAt: '2026-11-30T08:15:00Z',
          },
          {
            id: 801,
            stepOrder: 2,
            approverFullName: 'Purchase Manager',
            approverEmail: 'purchase.manager@approval.com',
            status: 'PENDING',
            comments: null,
            actionAt: null,
          },
        ],
        history: [
          {
            id: 1,
            action: 'SUBMITTED',
            actionByFullName: 'Alice Submitter',
            actionByEmail: 'alice@approval.local',
            comments: 'Document submitted for approval',
            actionAt: '2026-11-30T08:00:00Z',
          },
          {
            id: 2,
            action: 'APPROVED',
            stepOrder: 1,
            actionByFullName: 'Purchase Reviewer',
            actionByEmail: 'purchase.reviewer@approval.com',
            comments: 'Level 1 technical specs verified',
            actionAt: '2026-11-30T08:15:00Z',
          },
        ],
      },
    };

    axiosClient.get.mockImplementation((url) => {
      if (url === '/auth/me') {
        return Promise.resolve({
          data: {
            id: 24,
            fullName: 'Purchase Manager',
            email: 'purchase.manager@approval.com',
            roles: ['APPROVER'],
            mustChangePassword: false,
          },
        });
      }
      if (url === '/approvals/dashboard') {
        return Promise.resolve({
          data: {
            pendingTasks: 1,
            approvedTasks: 4,
            rejectedTasks: 1,
          },
        });
      }
      if (url.startsWith('/approvals/pending')) {
        return Promise.resolve({ data: { content: [pendingTaskItem] } });
      }
      if (url.startsWith('/approvals/history')) {
        return Promise.resolve({ data: { content: [completedHistoryItem] } });
      }
      if (url === '/approvals/801') {
        return Promise.resolve({ data: taskDetailPayload });
      }
      return Promise.resolve({ data: {} });
    });

    axiosClient.post.mockResolvedValue({ data: {} });

    renderWithRouter(['/approver']);

    // Verify Approver Dashboard cards, sidebar link & pending task row
    expect(await screen.findByTestId('approver-pending-count')).toHaveTextContent('1');
    expect(screen.getByRole('link', { name: /Task Queue/i })).toBeInTheDocument();
    expect(screen.getByTestId('approver-approved-count')).toHaveTextContent('4');
    expect(screen.getByTestId('approver-rejected-count')).toHaveTextContent('1');
    expect(screen.getByText('Enterprise Firewall Purchase Request')).toBeInTheDocument();
    expect(screen.getByText('Level 2')).toBeInTheDocument();

    // Switch to History tab & back to Pending tab
    fireEvent.click(screen.getByRole('tab', { name: /My Review History/i }));
    expect(await screen.findByText('Previous Approved Invoice')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('tab', { name: /Pending Tasks/i }));

    // Click Review Document -> opens /approver/tasks/801
    fireEvent.click(await screen.findByRole('link', { name: /Review Document/i }));
    expect(await screen.findByRole('heading', { name: /Document Review/i })).toBeInTheDocument();
    expect(await screen.findByText(/firewall-pr\.pdf/i)).toBeInTheDocument();
    expect(
      screen.getAllByText(/Level 1 technical specs verified/i).length
    ).toBeGreaterThan(0);

    // Reject without comment -> must display error and NOT open confirmation or call backend
    fireEvent.click(screen.getByRole('button', { name: /Reject Document/i }));
    expect(
      await screen.findByText(/A rejection comment is required when rejecting a document/i)
    ).toBeInTheDocument();
    expect(axiosClient.post).not.toHaveBeenCalled();

    // Enter comment, click Reject Document -> opens Confirm Rejection? dialog -> Confirm Reject -> calls POST /approvals/801/reject
    fireEvent.change(screen.getByLabelText(/Review Comments/i), {
      target: { value: 'Needs competitive bid quote' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Reject Document/i }));
    expect(await screen.findByText(/Confirm Rejection\?/i)).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Confirm Reject/i }));

    await waitFor(() => {
      expect(axiosClient.post).toHaveBeenCalledWith('/approvals/801/reject', {
        comments: 'Needs competitive bid quote',
      });
    });
    expect(
      await screen.findByText(/Document rejected and workflow stopped/i)
    ).toBeInTheDocument();

    // Enter comment, click Approve Document -> opens Confirm Approval? dialog -> Confirm Approve -> calls POST /approvals/801/approve
    const commentBox = await screen.findByLabelText(/Review Comments/i);
    fireEvent.change(commentBox, {
      target: { value: 'Budget verified and approved for Q4' },
    });
    const approveBtn = await screen.findByRole('button', { name: /Approve Document/i });
    fireEvent.click(approveBtn);
    expect(await screen.findByText(/Confirm Approval\?/i)).toBeInTheDocument();
    fireEvent.click(await screen.findByRole('button', { name: /Confirm Approve/i }));

    await waitFor(() => {
      expect(axiosClient.post).toHaveBeenCalledWith('/approvals/801/approve', {
        comments: 'Budget verified and approved for Q4',
      });
    });
  }, 15000);

  it('enforces must_change_password redirect on login and blocks approver routes until password is changed', async () => {
    // 1. Login as Approver with mustChangePassword: true -> redirects to /change-password
    axiosClient.get.mockRejectedValueOnce({ response: { status: 401 } });
    axiosClient.post.mockResolvedValueOnce({
      data: {
        accessToken: 'jwt-temp-approver',
        tokenType: 'Bearer',
        expiresInMs: 86400000,
        user: {
          id: 21,
          fullName: 'Invoice Reviewer',
          email: 'invoice.reviewer@approval.com',
          roles: ['APPROVER'],
          mustChangePassword: true,
        },
      },
    });

    const { unmount } = renderWithRouter(['/login']);
    expect(await screen.findByRole('heading', { name: /Sign In/i })).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText(/Email Address/i), {
      target: { value: 'invoice.reviewer@approval.com' },
    });
    fireEvent.change(screen.getByLabelText(/Password/i), {
      target: { value: 'InitialPass123!' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Sign In/i }));

    expect(
      await screen.findByRole('heading', { name: /Change Password/i })
    ).toBeInTheDocument();
    expect(
      screen.getByText(/Normal task actions are disabled until you set a new personal password/i)
    ).toBeInTheDocument();
    unmount();

    // 2. Attempting to access /approver or /approver/tasks/801 while mustChangePassword is true redirects to /change-password
    axiosClient.get.mockImplementation((url) => {
      if (url === '/auth/me') {
        return Promise.resolve({
          data: {
            id: 21,
            fullName: 'Invoice Reviewer',
            email: 'invoice.reviewer@approval.com',
            roles: ['APPROVER'],
            mustChangePassword: true,
          },
        });
      }
      if (url === '/notifications') {
        return Promise.resolve({ data: { unreadCount: 0, notifications: [] } });
      }
      return Promise.resolve({ data: {} });
    });

    const { unmount: unmountBlocked } = renderWithRouter(['/approver/tasks/801']);
    expect(
      await screen.findByRole('heading', { name: /Change Password/i })
    ).toBeInTheDocument();
    expect(axiosClient.get).not.toHaveBeenCalledWith('/approvals/801');
    unmountBlocked();

    // 3. Submitting valid new password calls /auth/change-password and redirects to /approver
    axiosClient.get.mockImplementation((url) => {
      if (url === '/auth/me') {
        return Promise.resolve({
          data: {
            id: 21,
            fullName: 'Invoice Reviewer',
            email: 'invoice.reviewer@approval.com',
            roles: ['APPROVER'],
            mustChangePassword: true,
          },
        });
      }
      if (url === '/approvals/dashboard') {
        return Promise.resolve({
          data: { pendingTasks: 0, approvedTasks: 0, rejectedTasks: 0 },
        });
      }
      if (url.startsWith('/approvals/pending') || url.startsWith('/approvals/history')) {
        return Promise.resolve({ data: { content: [] } });
      }
      return Promise.resolve({ data: {} });
    });

    axiosClient.post.mockResolvedValueOnce({
      data: {
        id: 21,
        fullName: 'Invoice Reviewer',
        email: 'invoice.reviewer@approval.com',
        roles: ['APPROVER'],
        mustChangePassword: false,
      },
    });

    renderWithRouter(['/approver']);
    expect(
      await screen.findByRole('heading', { name: /Change Password/i })
    ).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText(/Current Password/i), {
      target: { value: 'InitialPass123!' },
    });
    fireEvent.change(screen.getByLabelText(/^New Password/i), {
      target: { value: 'PersonalStrong456!' },
    });
    fireEvent.change(screen.getByLabelText(/Confirm New Password/i), {
      target: { value: 'PersonalStrong456!' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Update Password/i }));

    await waitFor(() => {
      expect(axiosClient.post).toHaveBeenCalledWith('/auth/change-password', {
        currentPassword: 'InitialPass123!',
        newPassword: 'PersonalStrong456!',
      });
    });

    expect(
      await screen.findByRole('heading', { name: /Approver Task Queue/i })
    ).toBeInTheDocument();
  });

  it('displays in-app notifications popover, marks notifications read, and opens Admin complete document history timeline', async () => {
    const fullTrackedDoc = {
      id: 101,
      title: 'Q4 AWS Infrastructure Invoice',
      description: 'Cloud hosting invoice',
      documentTypeCode: 'INVOICE',
      documentTypeName: 'Invoice',
      submittedById: 10,
      submittedByFullName: 'Alice Submitter',
      submittedByEmail: 'alice@approval.com',
      originalFilename: 'aws-q4.pdf',
      mimeType: 'application/pdf',
      fileSize: 32000,
      status: 'REJECTED',
      submittedAt: '2026-11-30T07:00:00Z',
      approvalRequests: [
        {
          id: 301,
          stepOrder: 1,
          approverFullName: 'Invoice Reviewer',
          approverEmail: 'invoice.reviewer@approval.com',
          status: 'REJECTED',
          assignedAt: '2026-11-30T07:00:00Z',
          actionAt: '2026-11-30T07:30:00Z',
          comments: 'Duplicate vendor invoice number',
        },
        {
          id: 302,
          stepOrder: 2,
          approverFullName: 'Invoice Manager',
          approverEmail: 'invoice.manager@approval.com',
          status: 'CANCELLED',
          assignedAt: null,
          actionAt: '2026-11-30T07:30:00Z',
          comments: 'Cancelled due to Level 1 rejection',
        },
      ],
      history: [
        {
          id: 1,
          action: 'SUBMITTED',
          actionByFullName: 'Alice Submitter',
          actionByEmail: 'alice@approval.com',
          comments: 'Document submitted for approval',
          actionAt: '2026-11-30T07:00:00Z',
        },
        {
          id: 2,
          action: 'REJECTED',
          stepOrder: 1,
          actionByFullName: 'Invoice Reviewer',
          actionByEmail: 'invoice.reviewer@approval.com',
          comments: 'Duplicate vendor invoice number',
          actionAt: '2026-11-30T07:30:00Z',
        },
        {
          id: 3,
          action: 'CANCELLED',
          stepOrder: 2,
          actionByFullName: 'Invoice Reviewer',
          actionByEmail: 'invoice.reviewer@approval.com',
          comments: 'Cancelled due to Level 1 rejection',
          actionAt: '2026-11-30T07:30:00Z',
        },
      ],
    };

    axiosClient.get.mockImplementation((url) => {
      if (url === '/auth/me') {
        return Promise.resolve({
          data: {
            id: 1,
            fullName: 'System Admin',
            email: 'admin@approval.local',
            roles: ['ADMIN'],
            mustChangePassword: false,
          },
        });
      }
      if (url === '/notifications') {
        return Promise.resolve({
          data: {
            unreadCount: 1,
            notifications: [
              {
                id: 77,
                documentId: 101,
                type: 'DOCUMENT_REJECTED',
                title: 'Document Rejected at Level 1',
                message: 'Invoice was rejected: Duplicate vendor invoice number',
                read: false,
                createdAt: '2026-11-30T07:30:00Z',
              },
            ],
          },
        });
      }
      if (url === '/admin/dashboard') {
        return Promise.resolve({ data: defaultDashboardPayload });
      }
      if (url === '/admin/approvers') {
        return Promise.resolve({ data: defaultApproversPayload });
      }
      if (url === '/admin/document-types') {
        return Promise.resolve({ data: defaultDocumentTypesPayload });
      }
      if (url === '/admin/documents/101') {
        return Promise.resolve({ data: fullTrackedDoc });
      }
      return Promise.resolve({ data: {} });
    });

    axiosClient.patch.mockResolvedValue({ data: { id: 77, read: true } });
    axiosClient.post.mockResolvedValue({ data: { unreadCount: 0, notifications: [] } });

    renderWithRouter(['/admin']);

    expect(await screen.findByText('Q4 AWS Infrastructure Invoice')).toBeInTheDocument();

    // 1. Open Notifications popover and mark notification read
    fireEvent.click(screen.getByRole('button', { name: /Notifications/i }));
    expect(await screen.findByText(/In-App Notifications \(1 unread\)/i)).toBeInTheDocument();
    expect(screen.getByText(/Document Rejected at Level 1/i)).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /Mark Read/i }));
    await waitFor(() => {
      expect(axiosClient.patch).toHaveBeenCalledWith('/notifications/77/read');
    });

    fireEvent.click(screen.getByRole('button', { name: /Mark All Read/i }));
    await waitFor(() => {
      expect(axiosClient.post).toHaveBeenCalledWith('/notifications/read-all');
    });

    // Close notifications popover before clicking View History
    fireEvent.click(screen.getByRole('button', { name: /Close Notifications/i }));

    // 2. Open Admin View History modal and verify complete tracking timeline
    const viewHistoryBtn = await screen.findByRole('button', { name: /View History/i });
    fireEvent.click(viewHistoryBtn);

    expect(
      await screen.findByText(/Complete Document Tracking & Audit History/i)
    ).toBeInTheDocument();
    expect(await screen.findByTestId('tracking-document-status')).toHaveTextContent(
      'Final / Current Status: REJECTED'
    );
    expect(screen.getAllByText(/Duplicate vendor invoice number/i).length).toBeGreaterThan(0);
    expect(screen.getAllByText(/CANCELLED/i).length).toBeGreaterThan(0);
  });

  it('filters upload extensions dynamically per document type and allows editing & resubmitting a rejected document', async () => {
    const rejectedDoc = {
      id: 777,
      title: 'Rejected Q4 Invoice',
      description: 'Original description',
      documentTypeCode: 'INVOICE',
      documentTypeName: 'Invoice',
      submittedById: 10,
      submittedByFullName: 'Alice Submitter',
      submittedByEmail: 'alice@approval.local',
      originalFilename: 'q4-invoice.pdf',
      mimeType: 'application/pdf',
      fileSize: 16384,
      status: 'REJECTED',
      approvalRequests: [
        {
          id: 951,
          stepOrder: 1,
          approverFullName: 'Invoice Reviewer',
          approverEmail: 'invoice.reviewer@approval.com',
          status: 'REJECTED',
          comments: 'Missing PO number',
        },
        {
          id: 952,
          stepOrder: 2,
          approverFullName: 'Invoice Manager',
          approverEmail: 'invoice.manager@approval.com',
          status: 'CANCELLED',
          comments: 'Cancelled due to Level 1 rejection',
        },
      ],
      history: [],
    };

    const pendingDoc = {
      ...rejectedDoc,
      id: 778,
      title: 'Pending PR',
      documentTypeCode: 'PURCHASE_REQUEST',
      documentTypeName: 'Purchase Request',
      status: 'PENDING',
      approvalRequests: [],
    };

    axiosClient.get.mockImplementation((url) => {
      if (url === '/auth/me') {
        return Promise.resolve({
          data: {
            id: 10,
            fullName: 'Alice Submitter',
            email: 'alice@approval.local',
            roles: ['SUBMITTER'],
            mustChangePassword: false,
          },
        });
      }
      if (url === '/documents/my/dashboard') {
        return Promise.resolve({
          data: {
            totalSubmissions: 2,
            pendingDocuments: 1,
            approvedDocuments: 0,
            rejectedDocuments: 1,
            recentDocuments: [rejectedDoc, pendingDoc],
          },
        });
      }
      if (url.startsWith('/documents/my')) {
        return Promise.resolve({ data: { content: [rejectedDoc, pendingDoc] } });
      }
      if (url === '/document-types/active') {
        return Promise.resolve({
          data: [
            {
              id: 1,
              code: 'INVOICE',
              name: 'Invoice',
              active: true,
              allowedExtensions: ['pdf'],
            },
            {
              id: 2,
              code: 'PURCHASE_REQUEST',
              name: 'Purchase Request',
              active: true,
              allowedExtensions: ['docx'],
            },
          ],
        });
      }
      return Promise.resolve({ data: {} });
    });

    axiosClient.put.mockResolvedValue({
      data: { ...rejectedDoc, title: 'Updated Q4 Invoice', status: 'PENDING' },
    });

    renderWithRouter(['/submitter']);

    // Only the REJECTED document shows an Edit & Resubmit button
    const editButtons = await screen.findAllByRole('button', { name: /Edit & Resubmit/i });
    expect(editButtons).toHaveLength(1);

    // Verify dynamic .extension restriction on Submit Document modal (INVOICE allows .pdf only)
    fireEvent.click(screen.getByRole('button', { name: /^Submit Document$/i }));
    const submitInput = await screen.findByTestId('document-file-input');
    expect(submitInput).toHaveAttribute('accept', '.pdf,application/pdf');

    const docxFile = new File(['PK'], 'request.docx', {
      type: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    });
    fireEvent.change(submitInput, { target: { files: [docxFile] } });
    expect(
      await screen.findByText(/Invalid file format for the selected document type\. Allowed: \.PDF/i)
    ).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /^Cancel$/i }));

    // Open Edit & Resubmit modal on rejected document, verify rejection reason, edit title, submit without replacing file
    fireEvent.click((await screen.findAllByRole('button', { name: /Edit & Resubmit/i }))[0]);
    expect(
      await screen.findByText(/Edit & Resubmit Rejected Document/i)
    ).toBeInTheDocument();
    expect(screen.getByText(/Missing PO number/i)).toBeInTheDocument();

    const titleField = screen.getByLabelText(/Document Title/i);
    fireEvent.change(titleField, { target: { value: 'Updated Q4 Invoice' } });
    fireEvent.click(screen.getByRole('button', { name: /Resubmit Document/i }));

    await waitFor(() => {
      expect(axiosClient.put).toHaveBeenCalledWith(
        '/documents/777/resubmit',
        expect.any(FormData),
        expect.objectContaining({
          headers: { 'Content-Type': 'multipart/form-data' },
        })
      );
    });
  });
});
