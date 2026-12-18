# D65 真库只读探针（MySQL）

生成时刻=2026-12-18 15:29:35　来源=temp_docs/D65/D65SqlProbe.java　模式=只读

连接目标=jdbc:mysql://127.0.0.1:3306/ai_db　catalog=ai_db　产品=MySQL 9.7.0-commercial

## SQL

```sql
SELECT COUNT(*) AS two_workflow_state_total FROM ai_db.two_workflow_state
```

|two_workflow_state_total|
|---|
|0|

返回行数=1

## SQL

```sql
SELECT COUNT(*) AS two_workflow_state_fixture_left FROM ai_db.two_workflow_state WHERE tenant_id LIKE 'two-fixture-%'
```

|two_workflow_state_fixture_left|
|---|
|0|

返回行数=1

## SQL

```sql
SELECT COUNT(*) AS two_workflow_run_total FROM ai_db.two_workflow_run
```

|two_workflow_run_total|
|---|
|0|

返回行数=1

## SQL

```sql
SELECT COUNT(*) AS two_workflow_run_fixture_left FROM ai_db.two_workflow_run WHERE tenant_id LIKE 'two-fixture-%'
```

|two_workflow_run_fixture_left|
|---|
|0|

返回行数=1

## SQL

```sql
SELECT COUNT(*) AS two_ticket_approval_total FROM ai_db.two_ticket_approval
```

|two_ticket_approval_total|
|---|
|41|

返回行数=1

## SQL

```sql
SELECT COUNT(*) AS two_ticket_approval_fixture_total FROM ai_db.two_ticket_approval WHERE tenant_id LIKE 'two-fixture-%'
```

|two_ticket_approval_fixture_total|
|---|
|41|

返回行数=1

## SQL

```sql
SELECT COUNT(*) AS two_auth_principal_total FROM ai_db.two_auth_principal
```

|two_auth_principal_total|
|---|
|0|

返回行数=1

## SQL

```sql
SELECT COUNT(*) AS ai_db_table_total FROM information_schema.TABLES WHERE TABLE_SCHEMA='ai_db'
```

|ai_db_table_total|
|---|
|57|

返回行数=1

## SQL

```sql
SELECT COUNT(*) AS two_prefix_tables FROM information_schema.TABLES WHERE TABLE_SCHEMA='ai_db' AND TABLE_NAME LIKE 'two%'
```

|two_prefix_tables|
|---|
|8|

返回行数=1

## SQL

```sql
SELECT TABLE_NAME, TABLE_ROWS AS est_rows FROM information_schema.TABLES WHERE TABLE_SCHEMA='ai_db' AND TABLE_NAME LIKE 'two%' ORDER BY TABLE_NAME
```

|TABLE_NAME|est_rows|
|---|---|
|two_auth_principal|1|
|two_spare_part_stock|0|
|two_ticket_approval|41|
|two_ticket_draft|0|
|two_vector_chunk_index|8|
|two_vector_index_task|3|
|two_workflow_run|0|
|two_workflow_state|0|

返回行数=8

