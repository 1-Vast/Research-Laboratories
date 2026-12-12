-- Rename the original seed accounts in place. A conflicting login must fail
-- this single statement rather than transferring roles or overwriting another user.
UPDATE users
SET username = CASE username
        WHEN 'admin_demo' THEN 'admin'
        WHEN 'pi_demo' THEN 'pi'
        WHEN 'leader_demo' THEN 'leader'
    END,
    email = CASE WHEN email = username || '@labflow.test'
        THEN REPLACE(email, '_demo@', '@') ELSE email END,
    updated_at = CURRENT_TIMESTAMP
WHERE username IN ('admin_demo', 'pi_demo', 'leader_demo');
