import { writeFileSync, mkdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

// Source of the checked-in contract. Keep request whitelists aligned with Input.fields in the services.
const str = (maxLength, nullable = false) => ({type: 'string', ...(maxLength ? {maxLength} : {}), ...(nullable ? {nullable: true} : {})});
const uuid = {type: 'string', format: 'uuid'};
const version = {type: 'integer', format: 'int64', minimum: 0};
const day = {type: 'string', format: 'date', nullable: true};
const time = {type: 'string', format: 'date-time'};
const choice = (...values) => ({type: 'string', enum: values});
const ref = name => ({$ref: `#/components/schemas/${name}`});
const object = (properties, required = [], additionalProperties = false) => ({type: 'object', properties, required, additionalProperties});
const page = name => object({items: {type: 'array', items: ref(name)}, nextCursor: {...str(), nullable: true}}, ['items', 'nextCursor']);
const reason = {...str(2000), minLength: 1};
const projectFields = {name: {...str(150), minLength: 1}, background: str(10000, true), goal: {...str(10000), minLength: 1}, scope: str(10000, true), startDate: day, endDate: day, timezone: {...str(80), example: 'Asia/Shanghai'}};
const milestoneFields = {title: {...str(150), minLength: 1}, goal: str(10000, true), dueDate: day, completionCriteria: {...str(10000), minLength: 1}};
const schemas = {
  Error: object({code: str(), message: str(), fieldErrors: {type: 'object', additionalProperties: str()}, requestId: str()}, ['code', 'message', 'fieldErrors', 'requestId']),
  Credentials: object({email: {...str(254), format: 'email'}, password: {...str(72), minLength: 10, description: 'UTF-8 编码也不得超过 72 字节；不裁剪密码。'}}, ['email', 'password']),
  Account: object({id: uuid, email: str(254)}, ['id', 'email']),
  Csrf: object({token: str(), headerName: str()}, ['token', 'headerName']),
  Success: object({success: {type: 'boolean'}}, ['success']),
  WorkspaceCreate: object({name: {...str(100), minLength: 1}}, ['name']),
  WorkspacePatch: object({name: {...str(100), minLength: 1}, version}, ['version']),
  Workspace: object({id: uuid, name: str(), role: choice('ADMIN', 'MEMBER'), version}, ['id', 'name', 'role', 'version']),
  Member: object({id: uuid, accountId: uuid, email: str(), role: {type: 'string', nullable: true}, status: {type: 'string', nullable: true}, version}, ['id', 'accountId', 'email', 'role', 'status', 'version']),
  WorkspaceRole: object({role: choice('ADMIN', 'MEMBER'), version}, ['role', 'version']),
  ProjectRole: object({role: choice('MANAGER', 'CONTRIBUTOR', 'VIEWER'), version}, ['role', 'version']),
  ProjectMemberCreate: object({accountId: uuid, role: choice('MANAGER', 'CONTRIBUTOR', 'VIEWER')}, ['accountId', 'role']),
  InvitationCreate: object({email: str(254), expiresInDays: {type: 'integer', minimum: 1, maximum: 30, default: 7}, identityVerified: {type: 'boolean', enum: [true], description: '管理员已线下核验此已注册账号的身份。'}}, ['email', 'identityVerified']),
  Invitation: object({id: uuid, email: str(), status: choice('PENDING', 'ACCEPTED', 'REVOKED', 'EXPIRED'), expiresAt: time, version}, ['id', 'email', 'status', 'expiresAt', 'version']),
  InvitationResult: object({invitation: ref('Invitation'), token: str(), invitationUrl: str()}, ['invitation']),
  AcceptInvitation: object({token: {...str(128), minLength: 1}}, ['token']),
  Version: object({version}, ['version']),
  ProjectCreate: object(projectFields, ['name', 'goal', 'timezone']),
  ProjectPatch: object({...projectFields, version}, ['version']),
  Project: object({id: uuid, workspaceId: uuid, ...projectFields, ownerId: uuid, status: choice('ACTIVE', 'ARCHIVED'), lifecycleVersion: version, version, role: choice('MANAGER', 'CONTRIBUTOR', 'VIEWER')}, ['id', 'workspaceId', 'name', 'goal', 'ownerId', 'status', 'timezone', 'lifecycleVersion', 'version', 'role']),
  OwnerTransfer: object({newOwnerId: uuid, version, reason}, ['newOwnerId', 'version', 'reason']),
  Action: object({version, reason}, ['version', 'reason']),
  MilestoneCreate: object(milestoneFields, ['title', 'completionCriteria']),
  MilestonePatch: object({...milestoneFields, version}, ['version']),
  Milestone: object({id: uuid, projectId: uuid, ...milestoneFields, status: choice('PLANNED', 'COMPLETED'), completedAt: {...time, nullable: true}, completionNote: str(10000, true), version}, ['id', 'projectId', 'title', 'completionCriteria', 'status', 'version']),
  Complete: object({version, reason, completionNote: {...str(10000), minLength: 1}}, ['version', 'reason', 'completionNote']),
  ChangeCreate: object({targetId: uuid, changeType: choice('REMOVE', 'DOWNGRADE'), targetRole: choice('MEMBER', 'CONTRIBUTOR', 'VIEWER')}, ['targetId', 'changeType']),
  WorkspaceChangePatch: object({version, refresh: {type: 'boolean', enum: [true]}}, ['version', 'refresh']),
  ProjectChangePatch: object({version, newOwnerId: {...uuid, nullable: true}, assignments: {type: 'object', description: '键为 module/responsibilityId。null 必须显式表示允许未指派的职责。', additionalProperties: {...uuid, nullable: true}}}, ['version']),
  Responsibility: object({id: str(), label: str(), version, allowUnassigned: {type: 'boolean'}}, ['id', 'label', 'version', 'allowUnassigned']),
  HandoverPlan: object({projectId: uuid, projectVersion: version, memberVersion: version, ownerId: uuid, newOwnerId: uuid, approved: {type: 'boolean'}, approvedBy: uuid, responsibilities: {type: 'object', additionalProperties: {type: 'array', items: ref('Responsibility')}}, assignments: {type: 'object', additionalProperties: {...uuid, nullable: true}}}, ['projectId', 'projectVersion', 'memberVersion', 'ownerId', 'approved', 'responsibilities', 'assignments']),
  Change: object({id: uuid, workspaceId: uuid, projectId: {...uuid, nullable: true}, targetId: uuid, changeType: choice('REMOVE', 'DOWNGRADE'), targetRole: {type: 'string', nullable: true}, status: choice('PENDING', 'CONFIRMED'), version, projects: {type: 'array', description: '仅空间视图返回，隐藏私有项目职责内容。', items: object({projectId: uuid, approved: {type: 'boolean'}}, ['projectId', 'approved'])}, plan: ref('HandoverPlan')}, ['id', 'workspaceId', 'projectId', 'targetId', 'changeType', 'targetRole', 'status', 'version']),
  Audit: object({id: uuid, actorId: uuid, action: str(), reason: str(2000, true), payload: {type: 'string', description: 'JSON 字符串，含 before / after；不含凭证。'}, createdAt: time}, ['id', 'actorId', 'action', 'payload', 'createdAt']),
};
for (const name of ['Workspace', 'Member', 'Project', 'Invitation', 'Milestone', 'Change', 'Audit']) schemas[`${name}Page`] = page(name);
const paths = {};
function endpoint(method, path, summary, input, output, options = {}) {
  const parameters = [...path.matchAll(/\{(\w+)\}/g)].map(m => ({name: m[1], in: 'path', required: true, schema: uuid}));
  if (method !== 'get') parameters.push({name: 'X-CSRF-TOKEN', in: 'header', required: true, schema: str(), description: '从 GET /auth/csrf 获取；登录后重新获取。'});
  if (method === 'post' && !path.startsWith('/auth/')) parameters.push({name: 'Idempotency-Key', in: 'header', required: true, schema: {...str(128), minLength: 1}, description: '同一操作重试复用此键；保留 24 小时，每次重试重新鉴权。'});
  if (output.endsWith('Page')) parameters.push({name: 'limit', in: 'query', schema: {type: 'integer', minimum: 1, maximum: 100, default: 20}}, {name: 'cursor', in: 'query', schema: str()});
  if (path === '/workspaces/{wid}/projects' && method === 'get') parameters.push({name: 'status', in: 'query', schema: choice('ACTIVE', 'ARCHIVED')}, {name: 'search', in: 'query', schema: str(150)});
  if (path.endsWith('/member-candidates')) parameters.push({name: 'search', in: 'query', schema: str(254)});
  const status = options.created ? '201' : '200';
  const responses = {[status]: {description: '成功', content: {'application/json': {schema: ref(output)}}}};
  for (const [code, description] of Object.entries({'401': '未登录或账号不可用', '403': '角色权限不足或 CSRF 无效', '404': '资源不可见或不存在', '409': '版本、状态、幂等键或交接冲突', '422': '参数校验失败', '429': '认证接口限流', '500': '服务器错误'})) responses[code] = {description, content: {'application/json': {schema: ref('Error')}}};
  paths[path] ??= {};
  paths[path][method] = {summary, operationId: method + path.replace(/[{}]/g, '').replaceAll('/', '_').replaceAll('-', '_'), tags: [path.startsWith('/auth') || path === '/me' ? '身份' : path.includes('membership-changes') ? '交接' : path.startsWith('/projects') ? '项目' : '工作空间'], parameters, ...(input ? {requestBody: {required: true, content: {'application/json': {schema: ref(input)}}}} : {}), responses, ...(options.public ? {security: []} : {}), ...(options.description ? {description: options.description} : {})};
}
endpoint('get', '/auth/csrf', '获取 CSRF 凭证', null, 'Csrf', {public: true});
endpoint('post', '/auth/register', '注册账号（默认关闭）', 'Credentials', 'Account', {public: true, created: true});
endpoint('post', '/auth/login', '登录并建立服务端会话', 'Credentials', 'Account', {public: true});
endpoint('post', '/auth/logout', '注销会话', null, 'Success');
endpoint('get', '/me', '当前账号', null, 'Account');
endpoint('get', '/workspaces', '已加入的空间', null, 'WorkspacePage');
endpoint('post', '/workspaces', '创建空间并成为管理员', 'WorkspaceCreate', 'Workspace', {created: true});
endpoint('get', '/workspaces/{wid}', '空间详情', null, 'Workspace');
endpoint('patch', '/workspaces/{wid}', '修改空间名称', 'WorkspacePatch', 'Workspace');
endpoint('get', '/workspaces/{wid}/members', '空间完整名册（管理员）', null, 'MemberPage');
endpoint('patch', '/workspaces/{wid}/members/{uid}', '调整空间角色（降权走交接）', 'WorkspaceRole', 'Member');
endpoint('get', '/workspaces/{wid}/invitations', '邀请记录', null, 'InvitationPage');
endpoint('post', '/workspaces/{wid}/invitations', '邀请已注册且已核验账号', 'InvitationCreate', 'InvitationResult', {created: true, description: 'token 和 invitationUrl 仅首次创建时返回，幂等重试不返回凭证。遗失时撤销重建。'});
endpoint('post', '/workspaces/{wid}/invitations/{iid}/revoke', '撤销邀请', 'Version', 'Invitation');
endpoint('post', '/invitations/accept', '接受绑定当前邮箱的邀请', 'AcceptInvitation', 'Workspace');
endpoint('get', '/workspaces/{wid}/projects', '本人已加入的项目', null, 'ProjectPage');
endpoint('post', '/workspaces/{wid}/projects', '创建项目并成为经理和负责人', 'ProjectCreate', 'Project', {created: true});
endpoint('get', '/projects/{pid}', '项目详情', null, 'Project');
endpoint('patch', '/projects/{pid}', '修改项目目标与周期', 'ProjectPatch', 'Project');
endpoint('get', '/projects/{pid}/members', '项目成员', null, 'MemberPage');
endpoint('get', '/projects/{pid}/member-candidates', '候选空间成员的最小身份信息', null, 'MemberPage');
endpoint('post', '/projects/{pid}/members', '添加项目成员', 'ProjectMemberCreate', 'Member', {created: true});
endpoint('patch', '/projects/{pid}/members/{uid}', '调整项目角色（降权走交接）', 'ProjectRole', 'Member');
endpoint('post', '/projects/{pid}/transfer-owner', '转交项目负责人', 'OwnerTransfer', 'Project');
for (const action of ['archive', 'restore']) endpoint('post', `/projects/{pid}/${action}`, action === 'archive' ? '归档项目' : '恢复项目', 'Action', 'Project');
endpoint('get', '/projects/{pid}/milestones', '里程碑列表', null, 'MilestonePage');
endpoint('post', '/projects/{pid}/milestones', '创建里程碑', 'MilestoneCreate', 'Milestone', {created: true});
endpoint('patch', '/projects/{pid}/milestones/{mid}', '编辑计划中的里程碑', 'MilestonePatch', 'Milestone');
endpoint('post', '/projects/{pid}/milestones/{mid}/complete', '人工确认完成', 'Complete', 'Milestone');
endpoint('post', '/projects/{pid}/milestones/{mid}/reopen', '重开里程碑', 'Action', 'Milestone');
for (const scope of ['workspaces/{wid}', 'projects/{pid}']) {
  const project = scope.startsWith('projects');
  endpoint('get', `/${scope}/membership-changes`, '成员变更与交接列表', null, 'ChangePage');
  endpoint('post', `/${scope}/membership-changes`, '发起退出或降权', 'ChangeCreate', 'Change', {created: true});
  endpoint('get', `/${scope}/membership-changes/{cid}`, '获取当前范围的交接清单', null, 'Change');
  endpoint('patch', `/${scope}/membership-changes/{cid}`, project ? '编辑项目交接方案' : '刷新空间交接清单并清除确认', project ? 'ProjectChangePatch' : 'WorkspaceChangePatch', 'Change');
  endpoint('post', `/${scope}/membership-changes/{cid}/confirm`, project ? '项目经理确认；空间变更需管理员最终提交' : '空间管理员最终提交全部交接', 'Action', 'Change');
  endpoint('get', `/${scope}/audit`, project ? '项目审计' : '空间审计（不包含私有项目内容）', null, 'AuditPage');
}
const document = {openapi: '3.0.3', info: {title: 'ProjectManager M01', version: '0.1.0', description: '同源 Session + CSRF。列表使用 UUID 游标；PATCH 字段白名单，未传不修改，可空字段允许 null。所有授权实时读取数据库。'}, servers: [{url: '/api/v1'}], security: [{session: []}], paths, components: {securitySchemes: {session: {type: 'apiKey', in: 'cookie', name: 'JSESSIONID'}}, schemas}};
const target = fileURLToPath(new URL('../backend/src/main/resources/static/api/m01-openapi.json', import.meta.url));
mkdirSync(fileURLToPath(new URL('../backend/src/main/resources/static/api', import.meta.url)), {recursive: true});
writeFileSync(target, JSON.stringify(document, null, 2) + '\n');
console.log(`Generated ${Object.values(paths).reduce((n, p) => n + Object.keys(p).length, 0)} operations.`);
