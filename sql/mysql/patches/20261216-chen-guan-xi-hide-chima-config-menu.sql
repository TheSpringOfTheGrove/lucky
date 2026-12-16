-- Current-customer-only menu adjustment for the chen-guan-xi deployment.
-- Keep the route, permission, role grants, and tenant-package grants intact;
-- only hide the navigation item so other customer branches remain unchanged.
UPDATE `system_menu`
SET `visible` = b'0',
    `updater` = '1',
    `update_time` = NOW()
WHERE `id` = 7130
  AND `name` = '吃码额度设定'
  AND `deleted` = b'0'
  AND `visible` <> b'0';
