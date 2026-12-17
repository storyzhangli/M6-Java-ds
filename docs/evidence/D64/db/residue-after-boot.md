# D64 真库残留探针

生成时刻=2026-12-17 16:47:52　库=ai_db　只读/谓词清理，零 DDL

```sql
SELECT TABLE_NAME, ENGINE, TABLE_COLLATION FROM information_schema.TABLES WHERE TABLE_SCHEMA='ai_db' AND TABLE_NAME LIKE 'two\_%' ORDER BY TABLE_NAME
SELECT 'two_auth_principal_fixture' k, COUNT(*) v FROM two_auth_principal WHERE user_id LIKE 'two-fixture-%' UNION ALL SELECT 'two_ticket_draft_fixture', COUNT(*) FROM two_ticket_draft WHERE actor_user_id LIKE 'two-fixture-%' UNION ALL SELECT 'two_ticket_approval_fixture', COUNT(*) FROM two_ticket_approval WHERE approver_user_id LIKE 'two-fixture-%' UNION ALL SELECT 'two_workflow_run_fixture', COUNT(*) FROM two_workflow_run WHERE tenant_id LIKE 'two-fixture-%'
SELECT COUNT(*) AS wf_total_rows, COALESCE(MAX(id),0) AS wf_max_id FROM two_workflow_run
```

## 结果

```
-- SELECT TABLE_NAME, ENGINE, TABLE_COLLATION FROM information_schema.TABLES WHERE TABLE_SCHEMA='ai_db' AND TABLE_NAME LIKE 'two\_%' ORDER BY TABLE_NAME
TABLE_NAME	ENGINE	TABLE_COLLATION	
two_auth_principal	InnoDB	utf8mb4_0900_ai_ci	
two_spare_part_stock	InnoDB	utf8mb4_0900_ai_ci	
two_ticket_approval	InnoDB	utf8mb4_0900_ai_ci	
two_ticket_draft	InnoDB	utf8mb4_0900_ai_ci	
two_vector_chunk_index	InnoDB	utf8mb4_0900_ai_ci	
two_vector_index_task	InnoDB	utf8mb4_0900_ai_ci	
two_workflow_run	InnoDB	utf8mb4_0900_ai_ci	

-- SELECT 'two_auth_principal_fixture' k, COUNT(*) v FROM two_auth_principal WHERE user_id LIKE 'two-fixture-%' UNION ALL SELECT 'two_ticket_draft_fixture', COUNT(*) FROM two_ticket_draft WHERE actor_user_id LIKE 'two-fixture-%' UNION ALL SELECT 'two_ticket_approval_fixture', COUNT(*) FROM two_ticket_approval WHERE approver_user_id LIKE 'two-fixture-%' UNION ALL SELECT 'two_workflow_run_fixture', COUNT(*) FROM two_workflow_run WHERE tenant_id LIKE 'two-fixture-%'
k	v	
two_auth_principal_fixture	0	
two_ticket_draft_fixture	0	
two_ticket_approval_fixture	41	
two_workflow_run_fixture	0	

-- SELECT COUNT(*) AS wf_total_rows, COALESCE(MAX(id),0) AS wf_max_id FROM two_workflow_run
wf_total_rows	wf_max_id	
0	0	

```
