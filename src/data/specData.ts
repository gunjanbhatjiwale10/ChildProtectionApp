export interface Requirement {
  id: string;
  priority: 'P0' | 'P1' | 'P2';
  area: string;
  summary: string;
  userStory: string;
  component: string;
  apiOrSchema: string;
  testId: string;
  screenMapping: string;
  status: 'Gated on M0 Review' | 'Gated on POC' | 'Gated on Spike' | 'Deferred to P2';
  enforcementMode: 'Standard & Managed' | 'Standard Best-Effort' | 'Managed Only' | 'Cloud Backend';
}

export interface ScreenSpec {
  id: string;
  app: 'Parent' | 'Child';
  module: string;
  name: string;
  purpose: string;
  primaryActions: string[];
  requiredStates: string[];
  apiTarget: string;
}

export interface UITestCase {
  id: string;
  area: string;
  passCondition: string;
}

export const SCREEN_INVENTORY: ScreenSpec[] = [
  // Parent Onboarding P01-P08
  { id: 'P01', app: 'Parent', module: 'Onboarding', name: 'Welcome', purpose: 'Introduce FamilyGuard and route new or returning guardians.', primaryActions: ['Create account', 'Sign in', 'View Terms/Privacy'], requiredStates: ['Default', 'Loading', 'Service unavailable'], apiTarget: 'Static / Auth Init' },
  { id: 'P02', app: 'Parent', module: 'Onboarding', name: 'Registration', purpose: 'Capture and validate parent credentials and legal consents.', primaryActions: ['Submit registration', 'Toggle password visibility', 'Accept terms'], requiredStates: ['Initial', 'Field errors', 'Submitting', 'Duplicate account', 'Network failure'], apiTarget: 'POST /v1/auth/register' },
  { id: 'P03', app: 'Parent', module: 'Onboarding', name: 'Verification', purpose: 'Verify guardian email or mobile via short-lived OTP challenge.', primaryActions: ['Enter OTP', 'Resend OTP', 'Change destination'], requiredStates: ['Awaiting code', 'Invalid', 'Expired', 'Verifying', 'Throttled'], apiTarget: 'POST /v1/auth/verify-otp' },
  { id: 'P04', app: 'Parent', module: 'Onboarding', name: 'Create Family', purpose: 'Establish isolated multi-tenant family workspace.', primaryActions: ['Enter family name', 'Upload optional image', 'Submit'], requiredStates: ['Default', 'Saving', 'Created', 'Conflict error'], apiTarget: 'POST /v1/families' },
  { id: 'P05', app: 'Parent', module: 'Onboarding', name: 'Add Child', purpose: 'Create child profile with privacy-preserving age band.', primaryActions: ['Enter child name', 'Select age band', 'Choose avatar', 'Save'], requiredStates: ['Default', 'Validation error', 'Saving', 'Saved'], apiTarget: 'POST /v1/families/{id}/children' },
  { id: 'P06', app: 'Parent', module: 'Onboarding', name: 'Pair Device', purpose: 'Generate 15-minute one-time pairing session and QR code.', primaryActions: ['Generate QR/code', 'Regenerate code', 'Cancel session'], requiredStates: ['Generating', 'Waiting for scan', 'Claimed', 'Expired', 'Error'], apiTarget: 'POST /v1/families/{id}/pairing-sessions' },
  { id: 'P07', app: 'Parent', module: 'Onboarding', name: 'Choose Control Mode', purpose: 'Explain Standard Companion vs Managed Mode (Device Owner) differences honestly.', primaryActions: ['Select Standard', 'Select Managed', 'View capability comparison', 'Continue'], requiredStates: ['Available', 'Compatibility check', 'Provisioning required', 'Error'], apiTarget: 'GET /v1/devices/{id}/capabilities' },
  { id: 'P08', app: 'Parent', module: 'Onboarding', name: 'Setup Checklist', purpose: 'Verify observable permissions and components before entering dashboard.', primaryActions: ['Open Android settings', 'Recheck diagnostics', 'Finish setup'], requiredStates: ['Checking', 'Incomplete', 'Complete', 'Permission missing', 'Check failed'], apiTarget: 'POST /v1/devices/{id}/heartbeat' },
  // Parent Home P09
  { id: 'P09', app: 'Parent', module: 'Home', name: 'Parent Dashboard', purpose: 'Balanced-density summary of child status, screen-time, top apps, protection, and pending requests.', primaryActions: ['Switch child/device', 'Open screen-time details', 'Review top apps', 'Review requests', 'Pull to refresh'], requiredStates: ['Loading skeleton', 'No device paired', 'Healthy', 'Degraded', 'Offline', 'Pending requests'], apiTarget: 'GET /v1/families/{id}/dashboard-summary' },
  // Parent Devices P10-P16
  { id: 'P10', app: 'Parent', module: 'Devices', name: 'Device List', purpose: 'Browse all enrolled family devices with active connection and sync states.', primaryActions: ['Select device', 'Add new device', 'Filter by status/child'], requiredStates: ['Loading', 'Empty', 'Online', 'Offline', 'Degraded', 'Error'], apiTarget: 'GET /v1/devices' },
  { id: 'P11', app: 'Parent', module: 'Devices', name: 'Device Details', purpose: 'Inspect hardware model, OS version, active mode, applied policy version, and health.', primaryActions: ['Open installed apps', 'Open activity log', 'Open setup diagnostics', 'Initiate unpair'], requiredStates: ['Fresh', 'Stale', 'Offline', 'Degraded', 'Revoked'], apiTarget: 'GET /v1/devices/{id}' },
  { id: 'P12', app: 'Parent', module: 'Devices', name: 'Device Setup Status', purpose: 'Granular diagnostic checklist for usage access, VPN state, and battery exclusions.', primaryActions: ['Launch Android settings intent', 'Re-run diagnostics', 'View troubleshooting guide'], requiredStates: ['Checking', 'All healthy', 'Missing permission', 'Service stopped', 'Stale'], apiTarget: 'GET /v1/devices/{id}/health' },
  { id: 'P13', app: 'Parent', module: 'Devices', name: 'Installed Applications', purpose: 'Search and inspect applications reported by permitted Android inventory mechanisms.', primaryActions: ['Search packages', 'Filter by category', 'Select app for rule creation'], requiredStates: ['Loading', 'Empty inventory', 'Permission missing', 'Stale inventory'], apiTarget: 'GET /v1/devices/{id}/inventory' },
  { id: 'P14', app: 'Parent', module: 'Devices', name: 'Application Details', purpose: 'View specific app metadata, today’s usage, current restriction, and mode compatibility.', primaryActions: ['Configure restriction', 'View weekly trend', 'Check mode support'], requiredStates: ['Allowed', 'Restricted', 'Pending delivery', 'Unsupported mode'], apiTarget: 'GET /v1/devices/{id}/inventory/{pkg}' },
  { id: 'P15', app: 'Parent', module: 'Devices', name: 'Device Activity', purpose: 'Paginated chronological timeline of package installs, uninstalls, and policy changes.', primaryActions: ['Filter by event type', 'Inspect event details', 'Load more'], requiredStates: ['Loading', 'Empty', 'Delayed arrival events', 'Offline', 'Error'], apiTarget: 'GET /v1/devices/{id}/events' },
  { id: 'P16', app: 'Parent', module: 'Devices', name: 'Unpair Device', purpose: 'Cryptographically revoke device credentials and remove from active family management.', primaryActions: ['Confirm unpair', 'Cancel', 'Re-authenticate with password/biometric'], requiredStates: ['Confirmation prompt', 'Revoking', 'Revoked', 'Network failure'], apiTarget: 'DELETE /v1/devices/{id}/enrollment' },
  // Parent App Rules P17-P21
  { id: 'P17', app: 'Parent', module: 'App Rules', name: 'App Management', purpose: 'Unified app catalog with current rules (Allowed, Limited, Blocked).', primaryActions: ['Search apps', 'Filter by rule status', 'Select app', 'Switch child context'], requiredStates: ['Loading', 'Empty', 'Inventory stale', 'Error'], apiTarget: 'GET /v1/families/{id}/app-rules' },
  { id: 'P18', app: 'Parent', module: 'App Rules', name: 'App Restriction Editor', purpose: 'Configure Allow, Limit, Schedule, or Block with explicit capability checks.', primaryActions: ['Choose rule mode', 'Configure duration/schedule', 'Save policy version', 'Cancel'], requiredStates: ['Editing', 'Saving', 'Server accepted', 'Pending device sync', 'Unsupported'], apiTarget: 'PUT /v1/families/{id}/policy' },
  { id: 'P19', app: 'Parent', module: 'App Rules', name: 'Usage Limits', purpose: 'Set daily foreground allowance, reset timezone, and weekday/weekend patterns.', primaryActions: ['Set hours/minutes', 'Choose active days', 'Save limit'], requiredStates: ['Editing', 'Invalid values', 'Saved', 'Pending sync'], apiTarget: 'PUT /v1/families/{id}/policy/limits' },
  { id: 'P20', app: 'Parent', module: 'App Rules', name: 'App Schedule', purpose: 'Define recurring allowed/blocked time windows with conflict resolution preview.', primaryActions: ['Add time window', 'Set start/end time', 'Select days', 'Save schedule'], requiredStates: ['Editing', 'Conflict detected', 'Saved', 'Pending sync'], apiTarget: 'PUT /v1/families/{id}/policy/schedules' },
  { id: 'P21', app: 'Parent', module: 'App Rules', name: 'Restricted Applications', purpose: 'Review all currently active app restrictions and their verified enforcement state.', primaryActions: ['Search restricted list', 'Edit rule', 'Remove rule with confirmation'], requiredStates: ['Empty', 'Pending sync', 'Acknowledged', 'Enforced', 'Stale'], apiTarget: 'GET /v1/devices/{id}/effective-rules' },
  // Parent Web Protection P22-P27
  { id: 'P22', app: 'Parent', module: 'Web Protection', name: 'Web Protection Overview', purpose: 'Show active filtering engine status, known platform limitations, and sub-module navigation.', primaryActions: ['Open website rules', 'Open category filters', 'Run diagnostics'], requiredStates: ['Not configured', 'Active', 'Degraded', 'VPN conflict', 'Unsupported'], apiTarget: 'GET /v1/devices/{id}/filter-status' },
  { id: 'P23', app: 'Parent', module: 'Web Protection', name: 'Website Rules', purpose: 'Manage parent-configured allowed and blocked domain lists under default-deny.', primaryActions: ['Search domains', 'Add domain', 'Delete rule', 'Filter allow/block'], requiredStates: ['Empty list', 'Loading', 'Duplicate error', 'Saved', 'Pending sync'], apiTarget: 'GET /v1/families/{id}/domain-rules' },
  { id: 'P24', app: 'Parent', module: 'Web Protection', name: 'Add Website Rule', purpose: 'Input, normalize, and validate domain hostname syntax and wildcard scope.', primaryActions: ['Enter domain', 'Select Allow or Block', 'Toggle subdomains', 'Save'], requiredStates: ['Input', 'Validation error', 'Saving', 'Conflict with mandatory block'], apiTarget: 'POST /v1/families/{id}/domain-rules' },
  { id: 'P25', app: 'Parent', module: 'Web Protection', name: 'Category Filtering', purpose: 'Enable mandatory adult, gambling, and gaming category overrides.', primaryActions: ['Toggle adult category', 'Toggle gambling', 'Toggle gaming', 'Save'], requiredStates: ['Loading', 'Saving', 'Pending device sync', 'Provider unavailable'], apiTarget: 'PUT /v1/families/{id}/policy/categories' },
  { id: 'P26', app: 'Parent', module: 'Web Protection', name: 'Filtering Activity', purpose: 'Minimal observable domain lookup log without retaining query strings or chat data.', primaryActions: ['Filter by outcome (Blocked/Allowed)', 'Filter by date/device', 'View detail'], requiredStates: ['No events', 'Events delayed', 'Partial telemetry', 'Error'], apiTarget: 'GET /v1/devices/{id}/filter-events' },
  { id: 'P27', app: 'Parent', module: 'Web Protection', name: 'Filtering Diagnostics', purpose: 'Troubleshoot TUN packet driver, DoT evasion, and 3P VPN collision states.', primaryActions: ['Execute test probe', 'View DNS latency', 'Open troubleshooting playbook'], requiredStates: ['Testing', 'Healthy', 'DoT leak detected', 'VPN conflict', 'Offline'], apiTarget: 'POST /v1/devices/{id}/filter-diagnostics' },
  // Parent Requests P28-P31
  { id: 'P28', app: 'Parent', module: 'Requests', name: 'Request Inbox', purpose: 'Review pending child requests for extra app time or blocked domains.', primaryActions: ['Select request', 'Filter pending vs history', 'Quick approve 15m'], requiredStates: ['Empty inbox', 'Pending requests', 'Expired requests', 'Refresh error'], apiTarget: 'GET /v1/families/{id}/extra-time-requests' },
  { id: 'P29', app: 'Parent', module: 'Requests', name: 'Request Details', purpose: 'Examine requested app, child reason, existing daily usage, and limits.', primaryActions: ['Approve extra time', 'Deny request', 'Return to inbox'], requiredStates: ['Pending review', 'Submitting decision', 'Approved', 'Denied', 'Expired'], apiTarget: 'GET /v1/extra-time-requests/{id}' },
  { id: 'P30', app: 'Parent', module: 'Requests', name: 'Approval Confirmation', purpose: 'Select approved duration, view monotonic expiration, and confirm grant.', primaryActions: ['Select 15/30/60m', 'Confirm approval', 'Cancel'], requiredStates: ['Editing duration', 'Submitting grant', 'Grant created', 'Sync waiting'], apiTarget: 'POST /v1/devices/{id}/extra-time-grants' },
  { id: 'P31', app: 'Parent', module: 'Requests', name: 'Request History', purpose: 'Audit log of historical requests with decision timestamps and approving guardian.', primaryActions: ['Filter by date range', 'Filter by outcome (Approved/Denied/Expired)'], requiredStates: ['Empty', 'Loading', 'Paginated log', 'Error'], apiTarget: 'GET /v1/families/{id}/request-history' },
  // Parent Settings P32-P38
  { id: 'P32', app: 'Parent', module: 'Settings', name: 'Notifications', purpose: 'Configure granular alert categories (installs, permission loss) and quiet hours.', primaryActions: ['Toggle event alerts', 'Set quiet hours', 'Save preferences'], requiredStates: ['Loading', 'Saving', 'Saved', 'OS notification disabled warning'], apiTarget: 'PUT /v1/parents/{id}/notification-settings' },
  { id: 'P33', app: 'Parent', module: 'Settings', name: 'Family Management', purpose: 'Invite secondary guardians and manage child profile metadata.', primaryActions: ['Invite guardian', 'Edit child profile', 'Remove member'], requiredStates: ['Active members', 'Invitation pending', 'Permission denied'], apiTarget: 'GET /v1/families/{id}/members' },
  { id: 'P34', app: 'Parent', module: 'Settings', name: 'Privacy & Consent', purpose: 'Display transparent DPDP Act disclosures, data retention periods, and consent versions.', primaryActions: ['Review consent record', 'Download privacy notice', 'Manage data rights'], requiredStates: ['Consent active', 'Update required', 'Offline cached notice'], apiTarget: 'GET /v1/families/{id}/consent-records' },
  { id: 'P35', app: 'Parent', module: 'Settings', name: 'Security', purpose: 'Manage guardian credentials, active sessions, and force logout across devices.', primaryActions: ['Change password', 'View active sessions', 'Revoke session'], requiredStates: ['Active sessions', 'Reauth required', 'Revoking', 'Success'], apiTarget: 'GET /v1/auth/sessions' },
  { id: 'P36', app: 'Parent', module: 'Settings', name: 'Subscription', purpose: 'Server-authoritative entitlement and device tier management.', primaryActions: ['View plan details', 'Upgrade allowance', 'Restore purchase'], requiredStates: ['Free tier', 'Active subscription', 'Billing error'], apiTarget: 'GET /v1/families/{id}/subscription' },
  { id: 'P37', app: 'Parent', module: 'Settings', name: 'Audit Log', purpose: 'Immutable chronological ledger of guardian policy edits, unpairs, and grants.', primaryActions: ['Filter by actor/action', 'Inspect audit metadata', 'Paginate'], requiredStates: ['Loading', 'Empty', 'Audit feed', 'Access denied'], apiTarget: 'GET /v1/families/{id}/audit-log' },
  { id: 'P38', app: 'Parent', module: 'Settings', name: 'Account Deletion', purpose: 'Self-serve GDPR/DPDP account and telemetry erasure request with impact warning.', primaryActions: ['Review erasure consequences', 'Re-authenticate', 'Confirm permanent deletion'], requiredStates: ['Impact review', 'Re-authenticating', 'Deletion queued', 'Failed'], apiTarget: 'POST /v1/families/{id}/delete-request' },

  // Child Application Screens C01-C11
  { id: 'C01', app: 'Child', module: 'Onboarding', name: 'Welcome', purpose: 'Transparent child introduction explaining parental controls and non-covert rules.', primaryActions: ['Start pairing', 'View how it works', 'Read privacy info'], requiredStates: ['Default', 'Offline', 'App update required'], apiTarget: 'Static Content' },
  { id: 'C02', app: 'Child', module: 'Onboarding', name: 'Pair Device', purpose: 'Scan parent QR code or enter 6-digit ephemeral pairing token.', primaryActions: ['Scan QR with camera', 'Enter manual code', 'Submit claim'], requiredStates: ['Camera permission', 'Scanning', 'Claiming', 'Expired code', 'Paired'], apiTarget: 'POST /v1/device-enrollments/claim' },
  { id: 'C03', app: 'Child', module: 'Onboarding', name: 'Permissions Setup', purpose: 'Transparent step-by-step guidance for granting UsageStats and VPN permissions.', primaryActions: ['Open usage access setting', 'Grant VPN configuration', 'Check setup'], requiredStates: ['Not requested', 'Settings opened', 'Granted', 'Denied', 'Check pending'], apiTarget: 'Child Agent Local DPC / Perms' },
  { id: 'C04', app: 'Child', module: 'Home', name: 'Device Status', purpose: 'Primary child home view showing connection status, sync freshness, and active rules.', primaryActions: ['Check sync status', 'Open today’s usage', 'Open help & recovery'], requiredStates: ['Healthy', 'Offline', 'Sync pending', 'Degraded', 'Revoked'], apiTarget: 'GET /v1/devices/{id}/policy' },
  { id: 'C05', app: 'Child', module: 'Home', name: 'Today\'s Usage', purpose: 'Transparent view of today’s screen-time, remaining minutes, and app breakdown.', primaryActions: ['Inspect app minutes', 'Request extra time', 'View reset clock'], requiredStates: ['Loading', 'Current usage', 'Stale data warning', 'No permission'], apiTarget: 'Local UsageStats + Sync' },
  { id: 'C06', app: 'Child', module: 'Controls', name: 'App Restriction Explanation', purpose: 'Explain why an app is locked (daily limit reached or bedtime schedule active).', primaryActions: ['Request extra time', 'Ask parent to review', 'Close explanation'], requiredStates: ['Daily limit reached', 'Scheduled bedtime', 'Policy pending', 'Error'], apiTarget: 'Local Policy Cache' },
  { id: 'C07', app: 'Child', module: 'Controls', name: 'Request Extra Time', purpose: 'Submit child request for 15, 30, or 60 minutes with optional reason.', primaryActions: ['Choose duration (15/30/60m)', 'Enter optional reason', 'Send request'], requiredStates: ['Input', 'Submitting', 'Request pending', 'Daily quota exceeded'], apiTarget: 'POST /v1/devices/{id}/extra-time-requests' },
  { id: 'C08', app: 'Child', module: 'Controls', name: 'Request Status', purpose: 'Live status of pending or answered extra-time request.', primaryActions: ['Refresh status', 'Cancel request', 'Acknowledge approved grant'], requiredStates: ['Waiting for parent', 'Approved', 'Denied', 'Expired'], apiTarget: 'GET /v1/devices/{id}/requests/{id}' },
  { id: 'C09', app: 'Child', module: 'Controls', name: 'Website Blocked Explanation', purpose: 'Transparent splash when web filter blocks an unapproved or adult domain.', primaryActions: ['Request website review', 'Go back', 'Open help'], requiredStates: ['Blocked domain', 'Adult/gambling rule', 'Offline cache block'], apiTarget: 'Local Filtering Engine' },
  { id: 'C10', app: 'Child', module: 'Support', name: 'Help & Support', purpose: 'Self-service recovery for connection drops, sync issues, and false positive blocks.', primaryActions: ['Read troubleshooting steps', 'Test connection', 'Contact support'], requiredStates: ['Offline guide', 'Diagnostics running', 'Support ticket submitted'], apiTarget: 'Static + Diagnostic Ping' },
  { id: 'C11', app: 'Child', module: 'Support', name: 'Privacy Information', purpose: 'Child-accessible transparency notice detailing what telemetry parents can and cannot see.', primaryActions: ['Read privacy notice', 'Inspect collected data categories', 'Return'], requiredStates: ['Current notice', 'Offline cached notice'], apiTarget: 'Static Legal Cache' }
];

export const UI_TEST_CASES: UITestCase[] = [
  { id: 'UI-001', area: 'Navigation', passCondition: 'Every screen has a verified entry route, back path, and persistent bottom-nav destination state.' },
  { id: 'UI-002', area: 'Responsive Layout', passCondition: 'Zero clipped text, card overflows, or hidden CTAs across compact (360dp) and expanded phone widths.' },
  { id: 'UI-003', area: 'State Handling', passCondition: 'Every server-backed screen handles Loading, Empty, Data, Network Error, and Retry gracefully.' },
  { id: 'UI-004', area: 'Offline & Stale UI', passCondition: 'Stale metrics display last-updated timestamps; zero false-freshness indicators while offline.' },
  { id: 'UI-005', area: 'Status Semantics', passCondition: 'Configured, Pending Sync, Acknowledged, and Enforced are visually and semantically distinct.' },
  { id: 'UI-006', area: 'Capability Gating', passCondition: 'Unsupported actions in Standard Mode are visibly disabled with explanatory modal copy.' },
  { id: 'UI-007', area: 'Pairing Security', passCondition: 'Expired, replayed, and malformed pairing tokens fail safely without exposing family credentials.' },
  { id: 'UI-008', area: 'Child Permissions', passCondition: 'Child sees transparent educational rationale before launching Android system settings dialogs.' },
  { id: 'UI-009', area: 'App Inventory', passCondition: 'Package visibility limits and inventory freshness timestamps are clearly communicated.' },
  { id: 'UI-010', area: 'Request Deduplication', passCondition: 'Duplicate approval submissions are prevented; expired requests cannot be approved.' },
  { id: 'UI-011', area: 'Extra-Time Sync', passCondition: 'Bonus time is never rendered as active on child device prior to cryptographic grant receipt.' },
  { id: 'UI-012', area: 'Web Filter Claims', passCondition: 'UI makes zero claims of universal bypass prevention or HTTPS page-content inspection.' },
  { id: 'UI-013', area: 'Privacy Access', passCondition: 'DPDP Act privacy disclosures accessible from both parent and child applications within 2 taps.' },
  { id: 'UI-014', area: 'Accessibility', passCondition: 'TalkBack semantics, scalable typography, 48dp touch targets, and accessible color contrast pass.' },
  { id: 'UI-015', area: 'Secret Redaction', passCondition: 'Zero passwords, pairing secrets, or child-entered sensitive reasons leak into UI logs or toasts.' },
  { id: 'UI-016', area: 'Audit Recording', passCondition: 'Every policy edit, approval, unpair, and deletion emits an immutable audit event with actor/timestamp.' }
];

export const REQUIREMENTS: Requirement[] = [
  {
    id: 'FR-001',
    priority: 'P0',
    area: 'Account',
    summary: 'Parent registration, authentication, sign-out, password recovery, session revocation',
    userStory: 'As a guardian, I want secure authentication and session management so only authorized guardians access family data.',
    component: 'Parent App / Identity Service',
    apiOrSchema: 'POST /v1/auth/*, ParentAccount',
    testId: 'TC-001, TC-002, UI-015',
    screenMapping: 'P01, P02, P03, P35',
    status: 'Gated on M0 Review',
    enforcementMode: 'Cloud Backend'
  },
  {
    id: 'FR-002',
    priority: 'P0',
    area: 'Family',
    summary: 'Create family tenant boundary and associate authenticated guardian role',
    userStory: 'As a guardian, I want to create an isolated family workspace that strictly prevents cross-tenant access.',
    component: 'Family Service',
    apiOrSchema: 'POST /v1/families, Family, FamilyMember',
    testId: 'TC-002, UI-016',
    screenMapping: 'P04, P33',
    status: 'Gated on M0 Review',
    enforcementMode: 'Cloud Backend'
  },
  {
    id: 'FR-003',
    priority: 'P0',
    area: 'Consent',
    summary: 'Show plain-language collection, purpose, limitations, retention, and deletion disclosures before monitoring',
    userStory: 'As a guardian and child, I want explicit transparent disclosure of what telemetry is collected prior to activation.',
    component: 'Parent App / Child Agent Onboarding',
    apiOrSchema: 'ConsentRecord',
    testId: 'TC-020, UI-013',
    screenMapping: 'P01, P02, P34, C01, C11',
    status: 'Gated on M0 Review',
    enforcementMode: 'Standard & Managed'
  },
  {
    id: 'FR-004',
    priority: 'P0',
    area: 'Pairing',
    summary: 'Generate one-time, short-lived family-linked pairing token/QR with cryptographic replay protection',
    userStory: 'As a guardian, I want to pair child devices safely using an ephemeral, single-use token with hashed server storage.',
    component: 'Enrollment Service',
    apiOrSchema: 'POST /v1/pairing-sessions, PairingSession',
    testId: 'TC-001, UI-007',
    screenMapping: 'P06, C02',
    status: 'Gated on M0 Review',
    enforcementMode: 'Standard & Managed'
  },
  {
    id: 'FR-005',
    priority: 'P0',
    area: 'Device Registry',
    summary: 'Store device ID, family, enrollment status, OS/app version, last seen, and verified hardware capability profile',
    userStory: 'As a guardian, I want to see enrolled devices and their verified hardware and permission capabilities.',
    component: 'Device Registry Service',
    apiOrSchema: 'GET /v1/devices, Device',
    testId: 'TC-001, TC-019, UI-006',
    screenMapping: 'P07, P10, P11',
    status: 'Gated on M0 Review',
    enforcementMode: 'Standard & Managed'
  },
  {
    id: 'FR-006',
    priority: 'P0',
    area: 'Inventory',
    summary: 'Submit initial permitted app/package inventory with minimum required metadata',
    userStory: 'As a guardian, I want an initial inventory snapshot of installed applications on the child device.',
    component: 'Child Agent / Inventory Service',
    apiOrSchema: 'POST /v1/devices/{id}/inventory, AppInventorySnapshot',
    testId: 'TC-003, UI-009',
    screenMapping: 'P13, P14',
    status: 'Gated on M0 Review',
    enforcementMode: 'Standard Best-Effort'
  },
  {
    id: 'FR-007',
    priority: 'P0',
    area: 'App Changes',
    summary: 'Detect/report install, uninstall, update, and reinstall using permitted Android mechanisms',
    userStory: 'As a guardian, I want real-time notifications when a child installs or uninstalls applications.',
    component: 'Child Agent (PackageMonitor) / Event Service',
    apiOrSchema: 'POST /v1/devices/{id}/events:batch, DeviceEvent',
    testId: 'TC-003, TC-004, TC-005',
    screenMapping: 'P09, P15, P32',
    status: 'Gated on M0 Review',
    enforcementMode: 'Standard Best-Effort'
  },
  {
    id: 'FR-008',
    priority: 'P0',
    area: 'Event Ingestion',
    summary: 'Authenticate, validate, deduplicate, and persist events idempotently with transactional guarantees',
    userStory: 'As an architect, I want idempotent batch event ingestion so retried network requests never generate duplicate records.',
    component: 'Event Service (Outbox Pattern)',
    apiOrSchema: 'POST /v1/devices/{id}/events:batch, DeviceEvent',
    testId: 'TC-004, TC-005',
    screenMapping: 'P15',
    status: 'Gated on M0 Review',
    enforcementMode: 'Cloud Backend'
  },
  {
    id: 'FR-009',
    priority: 'P0',
    area: 'Event History',
    summary: 'Display chronologically sorted event log with honest metadata, package tags, and late-arrival indicators',
    userStory: 'As a guardian, I want an accurate, non-fabricated event timeline showing when events actually occurred.',
    component: 'Parent App / Event Query API',
    apiOrSchema: 'GET /v1/devices/{id}/events, DeviceEvent',
    testId: 'TC-004, TC-005, UI-004',
    screenMapping: 'P09, P15',
    status: 'Gated on M0 Review',
    enforcementMode: 'Cloud Backend'
  },
  {
    id: 'FR-010',
    priority: 'P0',
    area: 'Notifications',
    summary: 'Send push hints for configured events via FCM while retaining authoritative event history in DB',
    userStory: 'As a guardian, I want timely push alerts without risking event loss if FCM delivery fails.',
    component: 'Notification Service / FCM',
    apiOrSchema: 'NotificationRecord, FCM Client',
    testId: 'TC-006, UI-010',
    screenMapping: 'P09, P32',
    status: 'Gated on M0 Review',
    enforcementMode: 'Cloud Backend'
  },
  {
    id: 'FR-011',
    priority: 'P0',
    area: 'Health Check',
    summary: 'Periodic heartbeat reporting agent version, policy version, and capability/permission state',
    userStory: 'As a guardian, I want to know if the child agent is actively checking in and applying rules.',
    component: 'Child Agent (Heartbeat) / Health Service',
    apiOrSchema: 'POST /v1/devices/{id}/heartbeat, Device',
    testId: 'TC-017, UI-004',
    screenMapping: 'P08, P09, P12, C04',
    status: 'Gated on M0 Review',
    enforcementMode: 'Standard & Managed'
  },
  {
    id: 'FR-012',
    priority: 'P0',
    area: 'Permission Loss',
    summary: 'Alert when a required, observable permission or capability is revoked by the user or OS',
    userStory: 'As a guardian, I want an immediate alert if the child revokes permissions or disables the agent.',
    component: 'Health Service / Parent App',
    apiOrSchema: 'POST /v1/devices/{id}/events:batch, DeviceEvent',
    testId: 'TC-017, UI-008',
    screenMapping: 'P08, P12, C03, C04',
    status: 'Gated on M0 Review',
    enforcementMode: 'Standard Best-Effort'
  },
  {
    id: 'FR-013',
    priority: 'P0',
    area: 'Policy Versioning',
    summary: 'Record immutable, auditable policy revisions with author ID, timestamp, and SHA-256 checksum',
    userStory: 'As an auditor, I want every policy modification versioned so config drift is instantly observable.',
    component: 'Policy Service',
    apiOrSchema: 'PUT /v1/families/{id}/policy, PolicyVersion',
    testId: 'TC-007, UI-005',
    screenMapping: 'P18, P21, P37',
    status: 'Gated on M0 Review',
    enforcementMode: 'Cloud Backend'
  },
  {
    id: 'FR-014',
    priority: 'P0',
    area: 'Policy Sync',
    summary: 'Authenticate device policy retrieval and report granular applied/degraded/unsupported status',
    userStory: 'As a child agent, I want to download the verified policy matching my hardware capabilities.',
    component: 'Policy Service / Child Agent',
    apiOrSchema: 'GET /v1/devices/{id}/policy, POST /policy-ack',
    testId: 'TC-007, TC-014, UI-005',
    screenMapping: 'P11, P14, P21, C04',
    status: 'Gated on M0 Review',
    enforcementMode: 'Standard & Managed'
  },
  {
    id: 'FR-015',
    priority: 'P0',
    area: 'Domain Allowlist',
    summary: 'Allow parent to add/edit/remove approved domains under default-deny, subject to filtering POC',
    userStory: 'As a guardian, I want to restrict web browsing to an explicit whitelist of approved educational domains.',
    component: 'Policy Service (Domain Manager)',
    apiOrSchema: 'DomainRule, PolicyVersion',
    testId: 'TC-008, TC-010',
    screenMapping: 'P22, P23, P24',
    status: 'Gated on POC',
    enforcementMode: 'Standard & Managed'
  },
  {
    id: 'FR-016',
    priority: 'P0',
    area: 'Mandatory Blocks',
    summary: 'Support mandatory gaming and adult-domain blocks that strictly override allowed domains',
    userStory: 'As a platform, I want safety blocks to take non-negotiable precedence over parent allowlist rules.',
    component: 'Policy Service / Filtering Engine',
    apiOrSchema: 'DomainRule (Mandatory Flag)',
    testId: 'TC-009',
    screenMapping: 'P24, P25',
    status: 'Gated on POC',
    enforcementMode: 'Standard & Managed'
  },
  {
    id: 'FR-017',
    priority: 'P0',
    area: 'Web Evaluation',
    summary: 'Evaluate supported hostname requests against policy; retain minimal telemetry without TLS decryption',
    userStory: 'As a child, I want assurance that my private HTTPS chat content or passwords are never intercepted.',
    component: 'Filtering Subsystem (VPN/DNS POC)',
    apiOrSchema: 'Filtering Engine Contract',
    testId: 'TC-011, TC-012, UI-012',
    screenMapping: 'P26, C09',
    status: 'Gated on POC',
    enforcementMode: 'Standard & Managed'
  },
  {
    id: 'FR-018',
    priority: 'P0',
    area: 'Filter Status',
    summary: 'Show honest operational status: active, pending, degraded, unsupported, or off with last status timestamp',
    userStory: 'As a guardian, I want to know if web filtering is actively running, degraded by another VPN, or bypassed.',
    component: 'Child Agent / Parent App UI',
    apiOrSchema: 'DeviceHealth.filter_state',
    testId: 'TC-013, TC-017, UI-005',
    screenMapping: 'P09, P22, P27, C04',
    status: 'Gated on M0 Review',
    enforcementMode: 'Standard & Managed'
  },
  {
    id: 'FR-019',
    priority: 'P0',
    area: 'Offline Cache',
    summary: 'Securely retain last-known-good policy for a defined offline period with approved staleness behavior',
    userStory: 'As a child device, I want rules to persist offline without locking me out of essential device functions.',
    component: 'Child Local SQLite / EncryptedPrefs',
    apiOrSchema: 'Local Policy Store',
    testId: 'TC-014, UI-004',
    screenMapping: 'C04, C05',
    status: 'Gated on M0 Review',
    enforcementMode: 'Standard & Managed'
  },
  {
    id: 'FR-020',
    priority: 'P1',
    area: 'Usage Tracking',
    summary: 'Track selected app usage using supported Android APIs after required user permission is granted',
    userStory: 'As a guardian, I want to measure daily screen time for specific gaming applications.',
    component: 'Child Agent (UsageMonitor)',
    apiOrSchema: 'AppUsageRecord, UsageStatsManager',
    testId: 'TC-015, UI-009',
    screenMapping: 'P09, P14, C05',
    status: 'Gated on Spike',
    enforcementMode: 'Standard Best-Effort'
  },
  {
    id: 'FR-021',
    priority: 'P1',
    area: 'Daily Limits',
    summary: 'Configure daily allowance, reset time, and timezone for selected apps',
    userStory: 'As a guardian, I want to enforce a 1-hour daily cap on social media apps that resets at midnight.',
    component: 'Policy Service',
    apiOrSchema: 'AppLimitRule',
    testId: 'TC-015',
    screenMapping: 'P18, P19, C05, C06',
    status: 'Gated on M0 Review',
    enforcementMode: 'Standard & Managed'
  },
  {
    id: 'FR-022',
    priority: 'P1',
    area: 'Schedules',
    summary: 'Configure allowed and blocked time windows for supported apps (e.g. bedtime, school hours)',
    userStory: 'As a guardian, I want to lock entertainment apps during school hours (8 AM - 3 PM).',
    component: 'Policy Service',
    apiOrSchema: 'AppScheduleRule',
    testId: 'TC-015',
    screenMapping: 'P18, P20, C06',
    status: 'Gated on M0 Review',
    enforcementMode: 'Standard & Managed'
  },
  {
    id: 'FR-023',
    priority: 'P1',
    area: 'Restriction Modes',
    summary: 'Offer monitor, limit, schedule, or block only where supported; state actual hardware capability',
    userStory: 'As a guardian, I want honest labeling if hard app suspension is impossible on an unmanaged phone.',
    component: 'Parent App / Child Adapter',
    apiOrSchema: 'PolicyCapabilityResponse',
    testId: 'TC-018, TC-019, UI-006',
    screenMapping: 'P14, P18, P21',
    status: 'Gated on M0 Review',
    enforcementMode: 'Standard & Managed'
  },
  {
    id: 'FR-024',
    priority: 'P1',
    area: 'Child Request',
    summary: 'Allow child to request extra time for a selected app and duration when limit is reached',
    userStory: 'As a child, I want to ask my parent for 15 minutes of extra time when completing a school project.',
    component: 'Child Agent UI / Request API',
    apiOrSchema: 'POST /v1/devices/{id}/extra-time-requests',
    testId: 'TC-016, UI-010',
    screenMapping: 'C06, C07, C08, P28',
    status: 'Gated on M0 Review',
    enforcementMode: 'Standard & Managed'
  },
  {
    id: 'FR-025',
    priority: 'P1',
    area: 'Approval',
    summary: 'Allow authorized parent to approve or reject extra-time requests with automatic expiry and audit trail',
    userStory: 'As a guardian, I want to approve 15 minutes of extra time from my notifications with one tap.',
    component: 'Parent App / Approval API',
    apiOrSchema: 'POST /v1/devices/{id}/extra-time-grants',
    testId: 'TC-016, UI-011',
    screenMapping: 'P28, P29, P30, P31',
    status: 'Gated on M0 Review',
    enforcementMode: 'Cloud Backend'
  },
  {
    id: 'FR-026',
    priority: 'P1',
    area: 'Parent Grant',
    summary: 'Allow parent-initiated bonus extra time without permanent policy modification',
    userStory: 'As a guardian, I want to reward good behavior with 30 bonus minutes without altering standard limits.',
    component: 'Parent App / Approval API',
    apiOrSchema: 'ExtraTimeGrant',
    testId: 'TC-016',
    screenMapping: 'P14, P30',
    status: 'Gated on M0 Review',
    enforcementMode: 'Cloud Backend'
  },
  {
    id: 'FR-027',
    priority: 'P1',
    area: 'Managed Mode',
    summary: 'Detect verified Device Owner / Profile Owner provisioning and enable only tested enterprise APIs',
    userStory: 'As an administrator, I want to activate hard app blocking and uninstall locks on managed hardware.',
    component: 'Child Agent (ManagedAdapter)',
    apiOrSchema: 'Device.capability_profile',
    testId: 'TC-019',
    screenMapping: 'P07, P11',
    status: 'Gated on M0 Review',
    enforcementMode: 'Managed Only'
  },
  {
    id: 'FR-028',
    priority: 'P1',
    area: 'Removal Messaging',
    summary: 'Explain ordinary-mode uninstall and factory-reset limits; never falsely claim unbreakable protection',
    userStory: 'As a guardian, I want transparent knowledge of standard Android OS bypasses and reset vectors.',
    component: 'Parent App / Documentation UI',
    apiOrSchema: 'UI Copy & Disclosures',
    testId: 'TC-018',
    screenMapping: 'P07, P11, P16',
    status: 'Gated on M0 Review',
    enforcementMode: 'Standard Best-Effort'
  },
  {
    id: 'FR-029',
    priority: 'P1',
    area: 'Tamper Signals',
    summary: 'Report observable signals such as permission loss, missing heartbeat, or stopped filter service',
    userStory: 'As a guardian, I want to be alerted if the child revokes background permissions or disables VPN.',
    component: 'Child Agent / Event Service',
    apiOrSchema: 'DeviceEvent (TAMPER_SUSPECTED)',
    testId: 'TC-017',
    screenMapping: 'P09, P12, P15',
    status: 'Gated on M0 Review',
    enforcementMode: 'Standard Best-Effort'
  },
  {
    id: 'FR-030',
    priority: 'P1',
    area: 'Unpair',
    summary: 'Revoke device enrollment after re-authentication; immediately reject subsequent API calls',
    userStory: 'As a guardian, I want to cleanly decommission a device and revoke all its authorization credentials.',
    component: 'Device Registry / Identity Service',
    apiOrSchema: 'DELETE /v1/devices/{id}/enrollment',
    testId: 'TC-021',
    screenMapping: 'P16, P37',
    status: 'Gated on M0 Review',
    enforcementMode: 'Cloud Backend'
  },
  {
    id: 'FR-031',
    priority: 'P1',
    area: 'Deletion',
    summary: 'Provide account and telemetry deletion workflow with clear retention rules under DPDP Act',
    userStory: 'As a guardian, I want to erase all child telemetry and personal family records from the service.',
    component: 'Account Service / Data Deletion Job',
    apiOrSchema: 'POST /v1/families/{id}/delete-request',
    testId: 'TC-020, TC-021',
    screenMapping: 'P34, P38',
    status: 'Gated on M0 Review',
    enforcementMode: 'Cloud Backend'
  },
  {
    id: 'FR-032',
    priority: 'P1',
    area: 'Audit Log',
    summary: 'Immutable audit log for pairing, policy changes, extra-time grants, unpairing, and deletion',
    userStory: 'As a system operator, I want an audit trail of all sensitive modifications with actor identification.',
    component: 'Audit Service',
    apiOrSchema: 'AuditRecord',
    testId: 'TC-002, TC-007, UI-016',
    screenMapping: 'P37',
    status: 'Gated on M0 Review',
    enforcementMode: 'Cloud Backend'
  },
  {
    id: 'FR-033',
    priority: 'P1',
    area: 'Rule Import/Export',
    summary: 'Optionally import/export domain rules with syntax preview, deduplication, and format validation',
    userStory: 'As an advanced parent, I want to import standard curated blocklists in CSV or JSON format.',
    component: 'Parent App / Policy Service',
    apiOrSchema: 'POST /v1/families/{id}/domain-rules:import',
    testId: 'TC-008',
    screenMapping: 'P23',
    status: 'Gated on M0 Review',
    enforcementMode: 'Cloud Backend'
  },
  {
    id: 'FR-034',
    priority: 'P1',
    area: 'Notification Settings',
    summary: 'Configure event categories, quiet hours, and push channels per guardian',
    userStory: 'As a guardian, I want to mute low-priority notifications during night hours.',
    component: 'Notification Service',
    apiOrSchema: 'ParentNotificationSettings',
    testId: 'TC-006',
    screenMapping: 'P32',
    status: 'Gated on M0 Review',
    enforcementMode: 'Cloud Backend'
  },
  {
    id: 'FR-035',
    priority: 'P2',
    area: 'Subscription',
    summary: 'Check server-authoritative plan entitlement before paid feature use',
    userStory: 'As a business operator, I want premium features gated on server-verified subscription status.',
    component: 'Entitlement Service',
    apiOrSchema: 'BillingEntitlement',
    testId: 'Commercial Review',
    screenMapping: 'P36',
    status: 'Deferred to P2',
    enforcementMode: 'Cloud Backend'
  },
  {
    id: 'FR-036',
    priority: 'P2',
    area: 'Usage Summaries',
    summary: 'Show daily/weekly aggregate usage for configured apps with category breakdowns',
    userStory: 'As a guardian, I want weekly summary reports showing trends in gaming vs education screen time.',
    component: 'Analytics Service',
    apiOrSchema: 'DailyUsageSummary',
    testId: 'Analytical Review',
    screenMapping: 'P09, P14',
    status: 'Deferred to P2',
    enforcementMode: 'Cloud Backend'
  }
];

export interface CapabilityComparison {
  feature: string;
  standardMode: string;
  managedMode: string;
  apiMechanism: string;
  physicalProofRequired: string;
  verdict: 'Supported' | 'Best-Effort Only' | 'Managed Only' | 'Platform Impossible';
}

export const CAPABILITY_MATRIX: CapabilityComparison[] = [
  {
    feature: 'Installed App Inventory Snapshot',
    standardMode: 'Restricted by Android 11+ package visibility rules. Requires explicit <queries> tags or QUERY_ALL_PACKAGES permission.',
    managedMode: 'Full, unrestricted inventory visibility via DevicePolicyManager.',
    apiMechanism: 'PackageManager.getInstalledPackages(), <queries>, DevicePolicyManager',
    physicalProofRequired: 'Test package enumeration on Samsung Android 14 and Pixel Android 15.',
    verdict: 'Best-Effort Only'
  },
  {
    feature: 'Real-Time App Install / Uninstall Detection',
    standardMode: 'Package broadcast listeners (ACTION_PACKAGE_ADDED / REMOVED). Susceptible to OEM background killing.',
    managedMode: 'Deterministic system callbacks and PackageInstaller session inspection.',
    apiMechanism: 'BroadcastReceiver, PackageInstaller.SessionCallback',
    physicalProofRequired: 'Verify broadcast latency within 60s when agent is backgrounded.',
    verdict: 'Best-Effort Only'
  },
  {
    feature: 'App Launch Blocking',
    standardMode: 'CANNOT prevent app launch. Only reactive overlay (SYSTEM_ALERT_WINDOW) after detecting foreground switch.',
    managedMode: 'Deterministic native OS-level launch prevention via setPackagesSuspended(). App icon dims in launcher.',
    apiMechanism: 'Standard: UsageStatsManager + Overlay; Managed: DevicePolicyManager.setPackagesSuspended()',
    physicalProofRequired: 'Demonstrate reactive overlay latency (<500ms) vs managed instant suspension on lab devices.',
    verdict: 'Managed Only'
  },
  {
    feature: 'Uninstall Protection',
    standardMode: 'CANNOT prevent uninstall. User can uninstall via Settings, Google Play, ADB, or Safe Mode at any time.',
    managedMode: 'Guaranteed protection. OS completely disables the "Uninstall" button and rejects adb uninstall.',
    apiMechanism: 'Standard: None guaranteed; Managed: DevicePolicyManager.setUninstallBlocked()',
    physicalProofRequired: 'Attempt drag-to-uninstall and Settings removal on physical hardware.',
    verdict: 'Managed Only'
  },
  {
    feature: 'Force-Stop & Safe Mode Prevention',
    standardMode: 'Zero protection. Child can force-stop the app in Settings or boot device into Safe Mode.',
    managedMode: 'Can forbid access to app details settings and disable Safe Mode reboot.',
    apiMechanism: 'UserManager.DISALLOW_SAFE_BOOT, DISALLOW_APPS_CONTROL',
    physicalProofRequired: 'Test reboot with volume keys held down; verify if agent resumes in managed mode.',
    verdict: 'Managed Only'
  },
  {
    feature: 'Web Filtering Persistence',
    standardMode: 'VpnService can be disconnected by user via Quick Settings or Android VPN settings.',
    managedMode: 'Can lock VPN to always-on and disallow bypass (setAlwaysOnVpnPackage with lockdown=true).',
    apiMechanism: 'Standard: VpnService.prepare(); Managed: DevicePolicyManager.setAlwaysOnVpnPackage()',
    physicalProofRequired: 'Attempt manual disconnection in Android Settings; check for immediate network drop.',
    verdict: 'Managed Only'
  },
  {
    feature: 'Background Execution Reliability',
    standardMode: 'Vulnerable to OEM deep sleep, Doze mode, and aggressive background battery killing.',
    managedMode: 'Elevated system priority exempt from aggressive OEM background termination.',
    apiMechanism: 'ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Foreground Service with persistent notification',
    physicalProofRequired: '24-hour idle drain and deep sleep test on physical Samsung and Xiaomi devices.',
    verdict: 'Best-Effort Only'
  }
];

export interface FilteringComparisonItem {
  criterion: string;
  vpnCandidate: string;
  dnsCandidate: string;
  winnerOrTradeoff: string;
}

export const FILTERING_COMPARISON: FilteringComparisonItem[] = [
  {
    criterion: 'Traffic Path Coverage',
    vpnCandidate: 'Captures all TCP and UDP traffic entering the local TUN interface (port 53, 853, 443).',
    dnsCandidate: 'Only observes DNS queries routed to the specific configured DNS resolver IP.',
    winnerOrTradeoff: 'VPN wins on comprehensive traffic inspection.'
  },
  {
    criterion: 'Private DNS (DoT) Evasion Risk',
    vpnCandidate: 'Can inspect or block outbound port 853 to prevent Android Private DNS bypass.',
    dnsCandidate: 'HIGH RISK: Android 9+ Private DNS routes DoT directly to provider, bypassing custom DNS resolvers completely.',
    winnerOrTradeoff: 'VPN avoids severe Android Private DNS bypass.'
  },
  {
    criterion: 'DoH / Chrome Secure DNS Evasion',
    vpnCandidate: 'Can inspect TLS ClientHello Server Name Indication (SNI) on port 443 without decrypting payloads.',
    dnsCandidate: 'BYPASSED: Chrome/browser DoH queries go over HTTPS directly to Cloudflare/Google, evading DNS filters.',
    winnerOrTradeoff: 'VPN inspects SNI; DNS fails against browser DoH.'
  },
  {
    criterion: 'VPN Coexistence',
    vpnCandidate: 'ZERO COEXISTENCE: Android permits only ONE active VpnService. Fails if child uses school or 3P VPN.',
    dnsCandidate: 'HIGH COEXISTENCE: Can coexist with most standard VPNs that respect system resolver configurations.',
    winnerOrTradeoff: 'DNS wins on coexistence with other VPNs.'
  },
  {
    criterion: 'Battery & CPU Overhead',
    vpnCandidate: 'Measurable overhead: User-space packet copying and packet header parsing in memory.',
    dnsCandidate: 'Virtually zero overhead: Standard system DNS resolution with no packet copying.',
    winnerOrTradeoff: 'DNS wins on battery, thermal footprint, and RAM.'
  },
  {
    criterion: 'Memory Footprint',
    vpnCandidate: 'Medium (25MB - 50MB RAM) for ring buffers and connection tracking tables.',
    dnsCandidate: 'Minimal (<10MB RAM) for configuration and status reporting.',
    winnerOrTradeoff: 'DNS wins on memory-constrained devices.'
  },
  {
    criterion: 'Offline Policy Enforcement',
    vpnCandidate: 'Deterministic: Evaluates domain against local SQLite cache without requiring live DNS lookups.',
    dnsCandidate: 'Dependent on DNS cache. Cannot block or allow un-cached domains while offline.',
    winnerOrTradeoff: 'VPN wins on deterministic local cache enforcement.'
  },
  {
    criterion: 'User Setup Friction',
    vpnCandidate: 'Moderate: Standard Android VPN consent dialog (1 system click).',
    dnsCandidate: 'High in Standard Mode: Requires manual typing/pasting of DoT hostname into Android Network Settings.',
    winnerOrTradeoff: 'VPN provides a much smoother consumer setup UX.'
  }
];

export interface MilestoneAcceptance {
  id: string;
  name: string;
  scope: string;
  deliverables: string[];
  acceptanceCriteria: string[];
  status: 'In Review' | 'Pending Approval' | 'Not Started' | 'Completed & Verified' | 'Approved' | 'Ready to Build';
}

export const MILESTONE_PLAN: MilestoneAcceptance[] = [
  {
    id: 'M0',
    name: 'Milestone 0: Requirements & Technical Foundation',
    scope: 'Unified Requirements Traceability Matrix, System Architecture, Repository Structure, Database DDL, API Contracts, Android Capability Matrix, VPN vs DNS POC Test Plan, Security Risk Register.',
    deliverables: [
      'Comprehensive Reconciled Specification (/docs/reconciled-specification.md)',
      'Requirements Traceability Matrix (36 FRs, 16 NFRs, 49 Screens P01-P38 / C01-C11)',
      'Multi-module Repository Blueprint',
      'PostgreSQL 16 Entity Relationship Schema & DDL',
      'API Module Breakdown & Contract Specs',
      'Android Standard vs Managed Capability Matrix',
      'VPN vs DNS Proof-of-Concept Protocol (TC-B01 to TC-B10)',
      'Security & Privacy Threat Model (STRIDE + Indian DPDP Act 2023)',
      'Interactive Architectural Spec Workbench'
    ],
    acceptanceCriteria: [
      'Full reconciliation of FRD v1.0, Refined Build Plan v1.1, and Screen-by-Screen UI Spec v1.0.',
      'Refined Build Plan controls the 3 critical decisions (Dual Modes, Gated Filtering POC, Private Testing).',
      'No application code written until Milestone 0 is formally reviewed and approved.'
    ],
    status: 'Approved'
  },
  {
    id: 'M1',
    name: 'Milestone 1: Design Foundation & Application Shells',
    scope: 'Modern Premium Material 3 Design System, Design Tokens, Reusable Components, Navigation Shells for Parent App (5 tabs) and Child App, Status Model, Preview Fixtures.',
    deliverables: [
      'Parent Navigation Shell (Home, Devices, Rules, Requests, Settings)',
      'Child Navigation Shell (Dashboard, Usage, Help, Privacy)',
      'Design Tokens: Primary navy (#173B70), Accent blue (#2878D0), Success (#E8F5EF), Warning (#FFF0D8)',
      'Status Chips (Configured, Pending, Acknowledged, Enforced, Failed, Unsupported, Unknown)',
      'Isolated Mock Repositories clearly labeled as mock'
    ],
    acceptanceCriteria: [
      'Zero claimed device enforcement with mock data.',
      'All 49 screens reachable in navigation graph skeleton with valid back-stack.',
      'Accessibility contrast and 48dp minimum touch targets validated.'
    ],
    status: 'Completed & Verified'
  },
  {
    id: 'M2',
    name: 'Milestone 2: Backend Foundation & Auth',
    scope: 'Spring Boot baseline, PostgreSQL schema migrations (Flyway), JWT authentication, Family management, Child profiles, OpenAPI documentation.',
    deliverables: [
      'Spring Boot REST APIs with Spring Security',
      'Flyway database migrations for 11 core tables',
      'Tenant isolation interceptors on family_id',
      'Automated API contract tests'
    ],
    acceptanceCriteria: [
      'Cross-tenant access strictly denied in automated tests.',
      '100% contract test pass on auth and family endpoints.'
    ],
    status: 'Completed & Verified'
  },
  {
    id: 'M3',
    name: 'Milestone 3: Pairing & Device Management',
    scope: 'Parent-child pairing (P06/C02), device registration, heartbeat (P08/C04), hardware capability reporting, unpairing (P16).',
    deliverables: [
      'Ephemeral 15-minute pairing session service',
      'Hardware capability negotiator probe',
      'Device unpair and immediate token revocation',
      'Automated Device Pairing Test Suite (13/13 passing)',
      'Interactive Device Management Workbench Console'
    ],
    acceptanceCriteria: [
      'Expired/reused pairing tokens fail safely.',
      'Device capability accurately reports standard vs managed mode.',
      'Heartbeat health degradation dynamically responds to permission revocation.'
    ],
    status: 'Completed & Verified'
  },
  {
    id: 'M4',
    name: 'Milestone 4: Policy Management & App Rules',
    scope: 'App restrictions (P17-P21), daily limits (P19), schedules (P20), policy versioning, device sync, and acknowledgement (C06).',
    deliverables: [
      'Policy compiler with conflict resolution & monotonic versioning',
      'Deterministic SHA-256 policy payload checksums',
      'Dual-mode Android PolicyEnforcer (Device Owner vs Standard Overlay)',
      'Emergency Instant Lock endpoint (P08) & device sync',
      'Automated Policy Engine Test Suite (17/17 passing)',
      'Interactive Policy Management & Device Simulation Console'
    ],
    acceptanceCriteria: [
      'Policy sync acknowledged and verified against SHA-256 checksums.',
      'Enforcement state accurately distinguishes acknowledged vs enforced.',
      'Mandatory blocks strictly override parental allowlists.'
    ],
    status: 'Completed & Verified'
  },
  {
    id: 'M5',
    name: 'Milestone 5: Requests & Approvals',
    scope: 'Child extra-time requests (C07/C08), parent inbox (P28-P30), time-bounded approvals, and audit logging (P31/P37).',
    deliverables: [
      'Extra-time request and grant lifecycle engine (15-min TTL, 409 deduplication)',
      'Guardian Approval Inbox (P28-P31) with biometric re-auth hook',
      'Ephemeral HMAC-signed grant generator with zero base policy drift (TC-018c)',
      'Direct parent-initiated bonus time grants (FR-026)',
      'Child companion monotonic countdown manager (ExtraTimeManager.kt)',
      'Automated Requests & Approvals Test Suite (13/13 passing)',
      'Interactive Requests & Approvals Workbench Console'
    ],
    acceptanceCriteria: [
      'Duplicate approvals prevented idempotently (HTTP 409 REQUEST_ALREADY_PENDING).',
      'Temporary grant cannot permanently mutate base policy (zero drift verified).',
      'Requests older than 15 minutes rejected with HTTP 410 REQUEST_EXPIRED.'
    ],
    status: 'Completed & Verified'
  },
  {
    id: 'M6',
    name: 'Milestone 6: Web Protection & POC Selection',
    scope: 'Execute physical-device VPN vs DNS POC (P22-P27, C09), evaluate scorecard, select production approach upon approval.',
    deliverables: [
      'Documented empirical POC test results across TC-B01 to TC-B10',
      'Production Dual-Mode Filter Adapters (VpnFilterService.kt & PrivateDnsManager.kt)',
      'Domain allowlist, category rules, and mandatory safety override engine (WebFilterEngine.kt)',
      'Zero HTTPS decryption compliance verification',
      'Automated Web Protection & POC Test Suite (14/14 passing)',
      'Interactive Web Protection & POC Benchmark Workbench Console'
    ],
    acceptanceCriteria: [
      'Empirical scorecard proof across all 10 criteria (TC-B01 to TC-B10).',
      'Zero claims of HTTPS page content decryption.',
      'Mandatory safety categories strictly override parental allowlists.'
    ],
    status: 'Completed & Verified'
  },
  {
    id: 'M7',
    name: 'Milestone 7: Hardening & Release Readiness',
    scope: 'Security audit, Indian DPDP Act 2023 compliance review, Google Play declarations, and 100-point release gate certification.',
    deliverables: [
      'Account deletion & cryptographic sanitization workflow (P38 / POST /v1/families/{id}/delete-request)',
      'Indian DPDP Act Section 11 Data Portability JSON Archive Export',
      'Google Play VpnService (local loopback 10.0.0.2 zero-tunneling) declaration',
      'Google Play QUERY_ALL_PACKAGES permitted Parental Control exemption justification',
      'Complete Google Play Console Data Safety Form audit responses',
      'OWASP Mobile Top 10 security audit matrix (100% PASS, zero high/critical items)',
      'Android R8/ProGuard obfuscation rules (proguard-rules.pro)',
      'Automated Release Hardening Test Suite (14/14 passing)',
      'Interactive Release Hardening & Compliance Console'
    ],
    acceptanceCriteria: [
      'Zero high/critical security findings across OWASP Mobile Top 10.',
      'Immediate revocation of enrolled child devices upon account deletion request.',
      'Child data export delivers complete history with zero credential or token leakage.',
      'Google Play declarations fully satisfy VpnService and package visibility criteria.',
      'Cumulative automated test pass across all milestones reaches 100/100 tests (100%).'
    ],
    status: 'Completed & Verified'
  }
];
