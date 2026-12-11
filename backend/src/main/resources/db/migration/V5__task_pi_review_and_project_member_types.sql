-- 项目负责人自己的任务交由本实验室 PI 验收，保留全部现有角色权限。
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r CROSS JOIN permissions p
WHERE r.code = 'PI' AND p.code = 'task:review'
  AND NOT EXISTS (
      SELECT 1 FROM role_permissions rp
      WHERE rp.role_id = r.id AND rp.permission_id = p.id
  );

-- 项目的负责人以 projects.leader_id 为准，原有成员资格及活跃状态保留。
UPDATE project_members
SET member_type = 'MEMBER'
WHERE member_type = 'LEADER'
  AND EXISTS (
      SELECT 1 FROM projects p
      WHERE p.id = project_members.project_id AND p.leader_id <> project_members.user_id
  );
