import { browserCredentialStore } from './credentialStore';
import { sessionFetch } from './sessionRequests';
import type { FeatureResponse } from './sessionRequests';

const DEFAULT_API_BASE_URL = 'https://shale-api-hsd6hrcya0g4amhv.southcentralus-01.azurewebsites.net';

export interface AuthenticatedUser {
  authenticated: boolean;
  userId: number;
  shaleClientId: number;
  email: string | null;
  displayName: string | null;
  nameFirst: string | null;
  nameLast: string | null;
  isAdmin: boolean;
  isAttorney: boolean;
  initials: string | null;
  color: string | null;
}


export interface CaseStatusSetting {
  id: number;
  name: string | null;
  closed: boolean;
  sortOrder: number | null;
  color: string | null;
  lifecycleKey: string | null;
  systemKey: string | null;
  shaleClientId: number | null;
}

export interface PracticeAreaSetting {
  id: number;
  name: string | null;
  color: string | null;
  active: boolean;
  deleted: boolean;
  systemKey: string | null;
  shaleClientId: number | null;
}

export interface LoginResponse {
  authenticated: boolean;
  tokenType: 'Bearer' | string;
  accessToken: string;
  expiresInSeconds: number;
  user: AuthenticatedUser;
}

export interface CaseSearchResult {
  caseId: number;
  caseNumber: string;
  caseName: string;
  caseStatus: string;
  responsibleAttorney: string;
  practiceArea: string;
  intakeDate: string | null;
  incidentDate?: string | null;
  solDate?: string | null;
  client: string;
}

export interface CaseTaskListItem {
  id: number;
  caseId: number;
  caseName: string | null;
  title: string | null;
  priorityId: number | null;
  dueAt: string | null;
  completedAt: string | null;
  assignedUserId?: number | null;
  assignedUserDisplayName?: string | null;
}

export interface TaskPriorityOption {
  id: number;
  name: string | null;
  sortOrder: number | null;
  colorHex: string | null;
}

export interface TaskDetail {
  id: number;
  shaleClientId: number;
  caseId: number;
  caseName: string | null;
  caseResponsibleAttorney: string | null;
  caseResponsibleAttorneyColor: string | null;
  caseNonEngagementLetterSent: boolean | null;
  title: string | null;
  description: string | null;
  dueAt: string | null;
  statusId: number | null;
  priorityId: number | null;
  completedAt: string | null;
  assignedUserId: number | null;
  assignedUserDisplayName: string | null;
  assignedUserColor: string | null;
  createdByDisplayName: string | null;
}


export interface TeamMemberSummary {
  id: number;
  firstName: string | null;
  lastName: string | null;
  displayName: string | null;
  email: string | null;
  phone: string | null;
  color: string | null;
  initials: string | null;
  admin: boolean;
  attorney: boolean;
}

export interface TeamMemberDetail extends TeamMemberSummary {
  shaleClientId: number;
}

export interface ContactSearchResult {
  id: number;
  displayName: string | null;
  email: string | null;
  phone: string | null;
}


export interface OrganizationSearchResult {
  id: number;
  name: string | null;
  organizationTypeId: number | null;
  organizationTypeName: string | null;
  phone: string | null;
  email: string | null;
  website: string | null;
  city: string | null;
  state: string | null;
}

export interface OrganizationRelatedCase {
  id: number;
  name: string | null;
  intakeDate: string | null;
  statuteOfLimitationsDate: string | null;
  responsibleAttorneyName: string | null;
  partyRoleName: string | null;
  side: string | null;
  primary: boolean;
  notes: string | null;
}

export interface CreateOrganizationRequest {
  phoneExtension?: string | null;
  faxExtension?: string | null;
  name: string;
  phone?: string | null;
  fax?: string | null;
  email?: string | null;
  website?: string | null;
  address1?: string | null;
  address2?: string | null;
  city?: string | null;
  state?: string | null;
  postalCode?: string | null;
  country?: string | null;
  notes?: string | null;
}

export interface UpdateOrganizationDetailsRequest {
  rowVer: string | null;
  name: string;
  phone?: ValueUpdate;
  fax?: ValueUpdate;
  email?: ValueUpdate;
  website?: string | null;
  address1?: string | null;
  address2?: string | null;
  city?: string | null;
  state?: string | null;
  postalCode?: string | null;
  country?: string | null;
  notes?: string | null;
}

export interface OrganizationDetail {
  phoneExtension?: string | null;
  faxExtension?: string | null;
  rowVer: string | null;
  id: number;
  shaleClientId: number;
  organizationTypeId: number | null;
  organizationTypeName: string | null;
  name: string | null;
  phone: string | null;
  fax: string | null;
  email: string | null;
  website: string | null;
  address1: string | null;
  address2: string | null;
  city: string | null;
  state: string | null;
  postalCode: string | null;
  country: string | null;
  notes: string | null;
  relatedCases: OrganizationRelatedCase[];
}

export interface ContactDetail {
  phoneExtension?: string | null;
  updatedAt: string | null;
  id: number;
  shaleClientId: number;
  name: string | null;
  firstName: string | null;
  lastName: string | null;
  displayName: string | null;
  email: string | null;
  phone: string | null;
  address: string | null;
  dateOfBirth: string | null;
  condition: string | null;
  deceased: boolean;
  client: boolean;
}

export interface CreateContactRequest {
  phoneExtension?: string | null;
  name: string | null;
  firstName: string | null;
  lastName: string | null;
  email: string | null;
  phone: string | null;
  address: string | null;
  dateOfBirth: string | null;
  condition: string | null;
  deceased: boolean;
}

export interface UpdateContactDetailsRequest {
  expectedUpdatedAt: string | null;
  name: string | null;
  firstName: string | null;
  lastName: string | null;
  email: ValueUpdate;
  phone: ValueUpdate;
  address: string | null;
  dateOfBirth: string | null;
  condition: string | null;
  deceased: boolean;
}

export interface CaseUpdate {
  id: number;
  caseId: number;
  noteText: string;
  createdAt: string | null;
  updatedAt: string | null;
  createdByUserId: number | null;
  createdByDisplayName: string;
}

export interface CaseStatusHistoryItem {
  caseStatusId: number;
  statusId: number;
  statusName: string;
  color: string | null;
  lifecycleKey: string | null;
  systemKey: string | null;
  closed: boolean;
  notes: string | null;
  effectiveDate: string | null;
  endDate: string | null;
  createdAt: string | null;
  updatedAt: string | null;
  primary: boolean;
  current: boolean;
}

export interface CaseRelatedContact {
  id: number;
  displayName: string | null;
  roleId: number | null;
  roleName: string | null;
  side: string | null;
  primary: boolean;
  email: string | null;
  phone: string | null;
}

export interface CaseDetail {
  caseId: number;
  caseNumber: string | null;
  caseName: string;
  description: string;
  caseStatus: string;
  responsibleAttorney: string | null;
  responsibleAttorneyId: number | null;
  practiceAreaId: number | null;
  callerDate: string | null;
  dateOfInjury: string | null;
  statuteOfLimitations: string | null;
  tortNoticeDeadline: string | null;
  summary: string;
  rowVer: string;
  relatedContacts: CaseRelatedContact[];
  statusHistory: CaseStatusHistoryItem[];
  mappedCaseDates: MappedCaseDateSnapshot[];
}

export interface MappedCaseDateSnapshot {
  key: string;
  systemKey: string;
  occurrenceId: number | null;
  caseDateTypeId: number | null;
  startsAt: string | null;
  endsAt: string | null;
  allDay: boolean;
  occurrenceRowVer: string | null;
  absent: boolean;
  absenceCaseRowVer: string | null;
}

export interface CreateCasePayload {
  caseName: string;
  caseNumber?: string | null;
  practiceAreaId: number;
  responsibleAttorneyUserId: number;
  caseDates: CreateMappedCaseDateInput[];
  summary?: string | null;
  description?: string | null;
}

export interface CreateMappedCaseDateInput {
  systemKey: 'intake' | 'date_of_injury' | 'statute_of_limitations' | 'tort_notice_deadline';
  caseDateTypeId?: number | null;
  startsAt: string;
  endsAt?: string | null;
  allDay: boolean;
}

export async function listEffectiveCaseDateTypes(accessToken: string): Promise<string[]> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/lookups/case-date-types`, {
    method: 'GET', headers: { Accept: 'application/json', Authorization: `Bearer ${accessToken}` },
  });
  if (!response.ok) throw new ApiError('Shale could not load Case Date families.', response.status);
  return response.json() as Promise<string[]>;
}

export interface ValueUpdate { action: 'RETAIN' | 'SET' | 'CLEAR'; value?: string; extension?: string }
export function contactValueUpdate(value: string, baseline: string | null, extension?: string, baselineExtension?: string | null): ValueUpdate {
  if (value === (baseline ?? '') && (extension === undefined || extension === (baselineExtension ?? ''))) return { action: 'RETAIN' };
  return value.trim() || extension?.trim() ? { action: 'SET', value, extension } : { action: 'CLEAR' };
}
async function validationFailure(response: FeatureResponse): Promise<ApiError> {
  const body = await response.json().catch(() => ({})) as { message?: string; fieldErrors?: FieldError[] };
  const errors = Array.isArray(body.fieldErrors) ? body.fieldErrors.filter(e => typeof e.field === 'string' && typeof e.message === 'string') : [];
  return new ApiError(errors.length ? errors.map(e => e.message).join(' ') : 'Check the details and try again.', response.status, errors);
}
export async function validateContactValue(token: string, kind: 'phone' | 'email', value: string, extension?: string): Promise<{ preview?: string; displayInput?: string; extension?: string | null } | null> {
  const response = await sessionFetch(token, `${apiBaseUrl()}/api/validation/contact-value`, {method:'POST',headers:{'Content-Type':'application/json',Authorization:`Bearer ${token}`},body:JSON.stringify({kind,value,extension})});
  if (response.status === 400) throw await validationFailure(response);
  if (!response.ok) throw new ApiError('Validation is temporarily unavailable. Save will validate this field.',response.status);
  return response.json() as Promise<{ preview?: string; displayInput?: string; extension?: string | null } | null>;
}

export interface FieldError { field: string; code: string; message: string }
export class ApiError extends Error {
  constructor(message: string, public readonly status: number, public readonly fieldErrors: FieldError[] = []) {
    super(message);
    this.name = 'ApiError';
  }
}

export function apiBaseUrl(): string {
  const configured = import.meta.env.VITE_SHALE_API_BASE_URL?.trim();
  return (configured || DEFAULT_API_BASE_URL).replace(/\/+$/, '');
}

export function storeAccessToken(accessToken: string): void {
  browserCredentialStore.store(accessToken);
}

export function readAccessToken(): string | null {
  return browserCredentialStore.read();
}

export function clearAccessToken(): void {
  browserCredentialStore.clear();
}

export async function login(email: string, password: string, signal?: AbortSignal): Promise<LoginResponse> {
  const response = await fetch(`${apiBaseUrl()}/api/auth/login`, {
    method: 'POST',
    signal,
    redirect: 'error',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'application/json',
    },
    body: JSON.stringify({ email, password }),
  });

  if (!response.ok) {
    // AuthController.login uses 401 for its generic invalid_credentials contract.
    // Validation, throttling and server failures do not establish bad credentials.
    throw new ApiError(response.status === 401
      ? 'The email or password was not accepted by Shale.'
      : 'Shale could not confirm sign-in.', response.status);
  }

  const body: unknown = await response.json();
  if (!body || typeof body !== 'object' || Array.isArray(body)) throw new ApiError('Shale returned an unusable sign-in response.', response.status);
  const result = body as Record<string, unknown>;
  if (result.authenticated !== true || result.tokenType !== 'Bearer'
    || typeof result.accessToken !== 'string' || !result.accessToken || /\s|[\u0000-\u001f\u007f]/.test(result.accessToken)
    || !Number.isSafeInteger(result.expiresInSeconds) || (result.expiresInSeconds as number) <= 0
    || !isAuthenticatedUser(result.user)) throw new ApiError('Shale returned an unusable sign-in response.', response.status);
  return body as LoginResponse;
}

export async function getCurrentUser(accessToken: string, signal?: AbortSignal): Promise<AuthenticatedUser> {
  const response = await fetch(`${apiBaseUrl()}/api/auth/me`, {
    method: 'GET',
    signal,
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (!response.ok) {
    throw new ApiError('Shale could not verify the signed-in user.', response.status);
  }

  const user: unknown = await response.json();
  if (!isAuthenticatedUser(user)) {
    throw new ApiError('Shale returned an unusable session verification response.', response.status);
  }
  return user;
}

function isAuthenticatedUser(value: unknown): value is AuthenticatedUser {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return false;
  const user = value as Record<string, unknown>;
  return user.authenticated === true
    && Number.isSafeInteger(user.userId) && (user.userId as number) > 0
    && Number.isSafeInteger(user.shaleClientId) && (user.shaleClientId as number) > 0
    && typeof user.isAdmin === 'boolean' && typeof user.isAttorney === 'boolean'
    && ['email', 'displayName', 'nameFirst', 'nameLast', 'initials', 'color']
      .every(field => user[field] === null || typeof user[field] === 'string');
}

// Bound the whole exchange, including response-body reading. Abort is uncertainty,
// never proof that the server did not commit revocation. No retry or credential queue.
export const LOGOUT_TIMEOUT_MS = 8_000;
export async function logout(accessToken: string, signal?: AbortSignal): Promise<void> {
  const controller = new AbortController();
  let timer: ReturnType<typeof setTimeout> | undefined;
  let cancel!: () => void;
  const cancelled = new Promise<never>((_resolve, reject) => {
    cancel = () => {
      reject(new Error('Server session revocation could not be confirmed.'));
      controller.abort();
    };
    timer = setTimeout(cancel, LOGOUT_TIMEOUT_MS);
  });
  signal?.addEventListener('abort', cancel, { once: true });
  try {
    if (signal?.aborted) cancel();
    else {
      const exchange = (async () => {
        const response = await fetch(`${apiBaseUrl()}/api/auth/logout`, {
          method: 'POST',
          redirect: 'error',
          headers: { Accept: 'application/json', Authorization: `Bearer ${accessToken}` },
          signal: controller.signal,
        });
        if (response.status !== 200) throw new ApiError('Server session revocation could not be confirmed.', response.status);
        const body: unknown = await response.json();
        // LogoutResponse.revoked is false for absent/invalid/ineligible tokens.
        // Neither a resolved fetch nor 401 establishes durable revocation.
        if (!body || typeof body !== 'object' || !('revoked' in body) || body.revoked !== true) {
          throw new Error('Server session revocation could not be confirmed.');
        }
      })();
      await Promise.race([exchange, cancelled]);
      return;
    }
    await cancelled;
  } finally {
    clearTimeout(timer);
    signal?.removeEventListener('abort', cancel);
  }
}
export async function searchCases(accessToken: string, query: string): Promise<CaseSearchResult[]> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/cases/search?query=${encodeURIComponent(query)}`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (!response.ok) {
    throw new ApiError('Shale could not search cases.', response.status);
  }

  return response.json() as Promise<CaseSearchResult[]>;
}

export async function createCase(accessToken: string, payload: CreateCasePayload): Promise<CaseDetail> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/cases`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify(payload),
  });

  if (!response.ok) {
    throw new ApiError('Shale could not create the case.', response.status);
  }

  return response.json() as Promise<CaseDetail>;
}


export interface UpdateCaseAssignmentPayload {
  practiceAreaId: number;
  responsibleAttorneyUserId: number;
}

export async function updateCaseAssignment(accessToken: string, caseId: number, payload: UpdateCaseAssignmentPayload): Promise<CaseDetail> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/cases/${caseId}/assignment`, {
    method: 'PATCH',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify(payload),
  });

  if (response.status === 404) {
    throw new ApiError('Shale could not find that case.', response.status);
  }

  if (!response.ok) {
    throw new ApiError('Shale could not save the case assignment.', response.status);
  }

  return response.json() as Promise<CaseDetail>;
}

export interface UpdateCaseCoreDetailsPayload {
  caseName: string;
  description: string;
  summary: string;
  expectedRowVer: string;
  mappedCaseDates: MappedCaseDateSnapshot[];
}

export async function updateCaseCoreDetails(accessToken: string, caseId: number, payload: UpdateCaseCoreDetailsPayload): Promise<CaseDetail> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/cases/${caseId}/core-details`, {
    method: 'PATCH',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify(payload),
  });

  if (response.status === 404) {
    throw new ApiError('Shale could not find that case.', response.status);
  }

  if (response.status === 409) {
    throw new ApiError('This case was changed by someone else. Refresh and try again.', response.status);
  }

  if (!response.ok) {
    throw new ApiError('Shale could not save the case details.', response.status);
  }

  return response.json() as Promise<CaseDetail>;
}


export async function getCaseDetail(accessToken: string, caseId: number): Promise<CaseDetail> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/cases/${caseId}`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (response.status === 404) {
    throw new ApiError('Shale could not find that case.', response.status);
  }

  if (!response.ok) {
    throw new ApiError('Shale could not load the case detail.', response.status);
  }

  return response.json() as Promise<CaseDetail>;
}


export async function listAssignedCases(accessToken: string): Promise<CaseSearchResult[]> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/cases/assigned`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (!response.ok) {
    throw new ApiError('Shale could not load your cases.', response.status);
  }

  return response.json() as Promise<CaseSearchResult[]>;
}

export async function listAssignedTasks(accessToken: string): Promise<CaseTaskListItem[]> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/tasks/assigned`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (!response.ok) {
    throw new ApiError('Shale could not load your tasks.', response.status);
  }

  return response.json() as Promise<CaseTaskListItem[]>;
}

export interface CreateCaseTaskPayload {
  title: string;
  description?: string;
  dueDate?: string;
}

export async function listCaseTasks(accessToken: string, caseId: number): Promise<CaseTaskListItem[]> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/cases/${caseId}/tasks`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (!response.ok) {
    throw new ApiError('Shale could not load the case tasks.', response.status);
  }

  return response.json() as Promise<CaseTaskListItem[]>;
}

export async function createCaseTask(accessToken: string, caseId: number, payload: CreateCaseTaskPayload): Promise<CaseTaskListItem[]> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/cases/${caseId}/tasks`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify(payload),
  });

  if (!response.ok) {
    throw new ApiError('Shale could not create the case task.', response.status);
  }

  return response.json() as Promise<CaseTaskListItem[]>;
}

export async function addCaseUpdate(accessToken: string, caseId: number, noteText: string): Promise<CaseUpdate[]> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/cases/${caseId}/updates`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify({ noteText }),
  });

  if (!response.ok) {
    throw new ApiError('Shale could not add the case update.', response.status);
  }

  return response.json() as Promise<CaseUpdate[]>;
}

export async function listCaseUpdates(accessToken: string, caseId: number): Promise<CaseUpdate[]> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/cases/${caseId}/updates`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (!response.ok) {
    throw new ApiError('Shale could not load the case updates.', response.status);
  }

  return response.json() as Promise<CaseUpdate[]>;
}

export interface UpdateTaskPayload {
  title: string;
  description?: string;
  dueDate?: string;
  priorityId?: number | null;
  assignedUserId?: number | null;
}


export async function listTaskPriorityLookups(accessToken: string): Promise<TaskPriorityOption[]> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/lookups/task-priorities`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (!response.ok) {
    throw new ApiError('Shale could not load task priorities.', response.status);
  }

  return response.json() as Promise<TaskPriorityOption[]>;
}

export async function updateTaskDetail(accessToken: string, taskId: number, payload: UpdateTaskPayload): Promise<TaskDetail> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/tasks/${taskId}`, {
    method: 'PATCH',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify(payload),
  });

  if (response.status === 404) {
    throw new ApiError('Shale could not find that task.', response.status);
  }

  if (!response.ok) {
    throw new ApiError('Shale could not update the task.', response.status);
  }

  return response.json() as Promise<TaskDetail>;
}

export async function completeTask(accessToken: string, taskId: number): Promise<TaskDetail> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/tasks/${taskId}/complete`, {
    method: 'PATCH',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (response.status === 404) {
    throw new ApiError('Shale could not find that task.', response.status);
  }

  if (!response.ok) {
    throw new ApiError('Shale could not complete the task.', response.status);
  }

  return response.json() as Promise<TaskDetail>;
}

export async function getTaskDetail(accessToken: string, taskId: number): Promise<TaskDetail> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/tasks/${taskId}`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (response.status === 404) {
    throw new ApiError('Shale could not find that task.', response.status);
  }

  if (!response.ok) {
    throw new ApiError('Shale could not load the task detail.', response.status);
  }

  return response.json() as Promise<TaskDetail>;
}


export async function searchContacts(accessToken: string, query: string): Promise<ContactSearchResult[]> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/contacts/search?query=${encodeURIComponent(query)}`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (!response.ok) {
    throw new ApiError('Shale could not search contacts.', response.status);
  }

  return response.json() as Promise<ContactSearchResult[]>;
}


export async function createContact(accessToken: string, request: CreateContactRequest): Promise<ContactDetail> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/contacts`, {
    method: 'POST',
    headers: {
      Accept: 'application/json',
      'Content-Type': 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify(request),
  });

  if (response.status === 400) {
    throw await validationFailure(response);
  }

  if (!response.ok) {
    throw new ApiError('Shale could not create the contact.', response.status);
  }

  return response.json() as Promise<ContactDetail>;
}

export async function updateContactDetails(accessToken: string, contactId: number, request: UpdateContactDetailsRequest): Promise<ContactDetail> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/v2/contacts/${contactId}`, {
    method: 'PATCH',
    headers: {
      Accept: 'application/json',
      'Content-Type': 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify({ details: { ...request, phone: undefined, email: undefined }, expectedUpdatedAt: request.expectedUpdatedAt, phone: request.phone, email: request.email }),
  });

  if (response.status === 400) {
    throw await validationFailure(response);
  }

  if (response.status === 404) {
    throw new ApiError('Shale could not find that contact.', response.status);
  }

  if (!response.ok) {
    throw new ApiError('Shale could not save the contact detail.', response.status);
  }

  return response.json() as Promise<ContactDetail>;
}

export async function getContactDetail(accessToken: string, contactId: number): Promise<ContactDetail> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/contacts/${contactId}`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (response.status === 404) {
    throw new ApiError('Shale could not find that contact.', response.status);
  }

  if (!response.ok) {
    throw new ApiError('Shale could not load the contact detail.', response.status);
  }

  return response.json() as Promise<ContactDetail>;
}


export async function createOrganization(accessToken: string, request: CreateOrganizationRequest): Promise<OrganizationDetail> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/organizations`, {
    method: 'POST',
    headers: {
      Accept: 'application/json',
      'Content-Type': 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify(request),
  });

  if (response.status === 400) {
    throw await validationFailure(response);
  }

  if (!response.ok) {
    throw new ApiError('Shale could not create the organization.', response.status);
  }

  return response.json() as Promise<OrganizationDetail>;
}

export async function searchOrganizations(accessToken: string, query: string): Promise<OrganizationSearchResult[]> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/organizations/search?query=${encodeURIComponent(query)}`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (!response.ok) {
    throw new ApiError('Shale could not search organizations.', response.status);
  }

  return response.json() as Promise<OrganizationSearchResult[]>;
}

export async function updateOrganizationDetails(accessToken: string, organizationId: number, request: UpdateOrganizationDetailsRequest): Promise<OrganizationDetail> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/v2/organizations/${organizationId}`, {
    method: 'PATCH',
    headers: {
      Accept: 'application/json',
      'Content-Type': 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify({ details: { ...request, phone: undefined, fax: undefined, email: undefined }, rowVer: request.rowVer, phone: request.phone, fax: request.fax, email: request.email }),
  });

  if (response.status === 400) {
    throw await validationFailure(response);
  }

  if (response.status === 404) {
    throw new ApiError('Shale could not find that organization.', response.status);
  }

  if (!response.ok) {
    throw new ApiError('Shale could not save the organization detail.', response.status);
  }

  return response.json() as Promise<OrganizationDetail>;
}

export async function getOrganizationDetail(accessToken: string, organizationId: number): Promise<OrganizationDetail> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/organizations/${organizationId}`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (response.status === 404) {
    throw new ApiError('Shale could not find that organization.', response.status);
  }

  if (!response.ok) {
    throw new ApiError('Shale could not load the organization detail.', response.status);
  }

  return response.json() as Promise<OrganizationDetail>;
}


export async function listCaseStatusLookup(accessToken: string): Promise<CaseStatusSetting[]> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/lookups/case-statuses`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (!response.ok) {
    throw new ApiError('Shale could not load case status options.', response.status);
  }

  return response.json() as Promise<CaseStatusSetting[]>;
}

export async function updateCaseStatus(accessToken: string, caseId: number, statusId: number): Promise<CaseDetail> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/cases/${caseId}/status`, {
    method: 'PATCH',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify({ statusId }),
  });

  if (response.status === 400) {
    throw new ApiError('Choose a valid case status before saving.', response.status);
  }

  if (response.status === 404) {
    throw new ApiError('Shale could not find that case.', response.status);
  }

  if (!response.ok) {
    throw new ApiError('Shale could not save the case status.', response.status);
  }

  return response.json() as Promise<CaseDetail>;
}

export async function listTeamMembers(accessToken: string): Promise<TeamMemberSummary[]> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/users`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (!response.ok) {
    throw new ApiError('Shale could not load the team directory.', response.status);
  }

  return response.json() as Promise<TeamMemberSummary[]>;
}

export async function getTeamMemberDetail(accessToken: string, userId: number): Promise<TeamMemberDetail> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/users/${userId}`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (response.status === 404) {
    throw new ApiError('Shale could not find that team member.', response.status);
  }

  if (!response.ok) {
    throw new ApiError('Shale could not load the team member detail.', response.status);
  }

  return response.json() as Promise<TeamMemberDetail>;
}


export async function listPracticeAreaLookups(accessToken: string): Promise<PracticeAreaSetting[]> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/lookups/practice-areas`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (!response.ok) {
    throw new ApiError('Shale could not load practice areas.', response.status);
  }

  return response.json() as Promise<PracticeAreaSetting[]>;
}

export async function listCaseStatusSettings(accessToken: string): Promise<CaseStatusSetting[]> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/settings/case-statuses`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (!response.ok) {
    throw new ApiError('Shale could not load case status settings.', response.status);
  }

  return response.json() as Promise<CaseStatusSetting[]>;
}

export async function listPracticeAreaSettings(accessToken: string): Promise<PracticeAreaSetting[]> {
  const response = await sessionFetch(accessToken, `${apiBaseUrl()}/api/settings/practice-areas`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (!response.ok) {
    throw new ApiError('Shale could not load practice area settings.', response.status);
  }

  return response.json() as Promise<PracticeAreaSetting[]>;
}
export interface RememberedConnection {
  connectionId: string; clientName: string; scopeMask: number; consentedAt: string;
  lastUsedAt: string | null; idleExpiresAt: string; state: 'CONNECTED' | 'DISCONNECTED' | 'EXPIRED' | 'UNAVAILABLE';
}
export async function listRememberedConnections(token: string, signal: AbortSignal): Promise<RememberedConnection[]> {
  const response = await sessionFetch(token, `${apiBaseUrl()}/api/mcp/connections`, {
    method: 'GET', signal, headers: { Accept: 'application/json', Authorization: `Bearer ${token}` }, cache: 'no-store',
  });
  try {
    if (!response.ok) throw new ApiError('Connected apps could not be loaded.', response.status);
    const body: unknown = await response.json();
    if (!Array.isArray(body) || body.length > 100 || body.some(row => !row || typeof row !== 'object'
      || typeof row.connectionId !== 'string' || !/^[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i.test(row.connectionId)
      || typeof row.clientName !== 'string' || ![1,2,3].includes(row.scopeMask)
      || !['CONNECTED','DISCONNECTED','EXPIRED','UNAVAILABLE'].includes(row.state)
      || ![row.consentedAt,row.idleExpiresAt].every(v => typeof v === 'string' && Number.isFinite(Date.parse(v)))
      || (row.lastUsedAt !== null && (typeof row.lastUsedAt !== 'string' || !Number.isFinite(Date.parse(row.lastUsedAt))))))
      throw new ApiError('Shale returned unusable connection information.', response.status);
    return body as RememberedConnection[];
  } finally { response.dispose(); }
}
export async function disconnectRememberedConnection(token: string, id: string, signal: AbortSignal): Promise<void> {
  if (!/^[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i.test(id)) throw new Error('A valid connection is required.');
  const response = await sessionFetch(token, `${apiBaseUrl()}/api/mcp/connections/${encodeURIComponent(id)}/disconnect`, {
    method: 'POST', signal, headers: { Accept: 'application/json', Authorization: `Bearer ${token}` },
  });
  try { if (response.status !== 204) throw new ApiError('Disconnect could not be confirmed. Reload connections to check its status.', response.status); }
  finally { response.dispose(); }
}

export interface TenantAiPolicy {
  enabled: boolean;
  rowVersion: string | null;
}

export async function tenantAiPolicy(token: string, signal: AbortSignal, expected?: TenantAiPolicy): Promise<TenantAiPolicy | null> {
  const endpoint = `${apiBaseUrl()}/api/settings/ai-connections`;
  const headers = { Accept: 'application/json', Authorization: `Bearer ${token}` };
  const response = await sessionFetch(token, expected ? `${endpoint}/enable` : endpoint, {
    method: expected ? 'POST' : 'GET', signal, cache: 'no-store',
    headers: expected ? { ...headers, 'Content-Type': 'application/json' } : headers,
    body: expected ? JSON.stringify({ rowVersion: expected.rowVersion }) : undefined,
  });
  try {
    if (!expected && response.status === 404) return null;
    if (!response.ok) throw new ApiError('Tenant AI connection settings are unavailable.', response.status);
    const policy: unknown = await response.json();
    if (!policy || typeof policy !== 'object' || !('enabled' in policy) || typeof policy.enabled !== 'boolean'
      || !('rowVersion' in policy) || (policy.rowVersion === null
        ? policy.enabled : typeof policy.rowVersion !== 'string' || !/^[0-9a-f]{16}$/.test(policy.rowVersion))
      || (expected && !policy.enabled)) {
      throw new ApiError('Shale returned unusable tenant AI policy information.', response.status);
    }
    return policy as TenantAiPolicy;
  } finally {
    response.dispose();
  }
}
