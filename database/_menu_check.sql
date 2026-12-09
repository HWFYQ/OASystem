SELECT permission_id, permission_code, permission_name FROM aoa_permission
WHERE permission_code IN ('ai:form:fill','ai:form:precheck','ai:process:summary','ai:process:risk','ai:speech:transcribe');

SELECT r.role_id, r.role_name, COUNT(*) AS granted
FROM aoa_role_permission rp
JOIN aoa_role_ r ON r.role_id = rp.role_id
JOIN aoa_permission p ON p.permission_id = rp.permission_id
WHERE p.permission_code IN ('ai:form:fill','ai:form:precheck','ai:process:summary','ai:process:risk','ai:speech:transcribe')
GROUP BY r.role_id, r.role_name
ORDER BY r.role_id;

SELECT setting_key, setting_value FROM aoa_system_setting WHERE setting_key LIKE 'ai.speech%';
