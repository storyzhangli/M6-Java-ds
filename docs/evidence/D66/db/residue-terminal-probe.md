# D66 真库只读探针（MySQL）

生成时刻=2026-12-19 20:13:38　来源=temp_docs/D66/D66SqlProbe.java　模式=只读

连接目标=jdbc:mysql://127.0.0.1:3306/ai_db　catalog=ai_db　产品=MySQL 9.7.0-commercial

## SQL

```sql
SELECT 'tables_total' AS k, CAST(COUNT(*) AS CHAR) AS v FROM information_schema.tables WHERE table_schema='ai_db';
```

|k|v|
|---|---|
|tables_total|58|

返回行数=1

## SQL

```sql
SELECT 'two_tables_count', CAST(COUNT(*) AS CHAR) FROM information_schema.tables WHERE table_schema='ai_db' AND table_name LIKE 'two\_%';
```

|two_tables_count|CAST(COUNT(*) AS CHAR)|
|---|---|
|two_tables_count|9|

返回行数=1

## SQL

```sql
SELECT 'two_tables_list', GROUP_CONCAT(table_name ORDER BY table_name) FROM information_schema.tables WHERE table_schema='ai_db' AND table_name LIKE 'two\_%';
```

|two_tables_list|GROUP_CONCAT(table_name ORDER BY table_name)|
|---|---|
|two_tables_list|two_auth_principal,two_mainline_step,two_spare_part_stock,two_ticket_approval,two_ticket_draft,two_vector_chunk_index,two_vector_index_task,two_workflow_run,two_workflow_state|

返回行数=1

## SQL

```sql
SELECT 'two_mainline_step_rows', CAST(COUNT(*) AS CHAR) FROM two_mainline_step;
```

|two_mainline_step_rows|CAST(COUNT(*) AS CHAR)|
|---|---|
|two_mainline_step_rows|0|

返回行数=1

## SQL

```sql
SELECT 'two_mainline_step_fixture', CAST(COUNT(*) AS CHAR) FROM two_mainline_step WHERE tenant_id LIKE 'two-fixture-%' OR session_id LIKE 'two-fixture-%' OR trace_id LIKE 'two-fixture-%';
```

|two_mainline_step_fixture|CAST(COUNT(*) AS CHAR)|
|---|---|
|two_mainline_step_fixture|0|

返回行数=1

## SQL

```sql
SELECT 'two_workflow_state_rows', CAST(COUNT(*) AS CHAR) FROM two_workflow_state;
```

|two_workflow_state_rows|CAST(COUNT(*) AS CHAR)|
|---|---|
|two_workflow_state_rows|0|

返回行数=1

## SQL

```sql
SELECT 'two_workflow_state_fixture', CAST(COUNT(*) AS CHAR) FROM two_workflow_state WHERE tenant_id LIKE 'two-fixture-%';
```

|two_workflow_state_fixture|CAST(COUNT(*) AS CHAR)|
|---|---|
|two_workflow_state_fixture|0|

返回行数=1

## SQL

```sql
SELECT 'two_workflow_run_rows', CAST(COUNT(*) AS CHAR) FROM two_workflow_run;
```

|two_workflow_run_rows|CAST(COUNT(*) AS CHAR)|
|---|---|
|two_workflow_run_rows|0|

返回行数=1

## SQL

```sql
SELECT 'two_workflow_run_fixture', CAST(COUNT(*) AS CHAR) FROM two_workflow_run WHERE tenant_id LIKE 'two-fixture-%';
```

|two_workflow_run_fixture|CAST(COUNT(*) AS CHAR)|
|---|---|
|two_workflow_run_fixture|0|

返回行数=1

## SQL

```sql
SELECT 'two_ticket_approval_rows', CAST(COUNT(*) AS CHAR) FROM two_ticket_approval;
```

|two_ticket_approval_rows|CAST(COUNT(*) AS CHAR)|
|---|---|
|two_ticket_approval_rows|0|

返回行数=1

## SQL

```sql
SELECT 'two_auth_principal_rows', CAST(COUNT(*) AS CHAR) FROM two_auth_principal;
```

|two_auth_principal_rows|CAST(COUNT(*) AS CHAR)|
|---|---|
|two_auth_principal_rows|0|

返回行数=1

## SQL

```sql
SELECT 'two_ticket_draft_rows', CAST(COUNT(*) AS CHAR) FROM two_ticket_draft;
```

|two_ticket_draft_rows|CAST(COUNT(*) AS CHAR)|
|---|---|
|two_ticket_draft_rows|0|

返回行数=1

## SQL

```sql
SELECT 'two_spare_part_stock_rows', CAST(COUNT(*) AS CHAR) FROM two_spare_part_stock;
```

|two_spare_part_stock_rows|CAST(COUNT(*) AS CHAR)|
|---|---|
|two_spare_part_stock_rows|0|

返回行数=1

## SQL

```sql
SELECT 'two_vector_chunk_index_rows', CAST(COUNT(*) AS CHAR) FROM two_vector_chunk_index;
```

|two_vector_chunk_index_rows|CAST(COUNT(*) AS CHAR)|
|---|---|
|two_vector_chunk_index_rows|8|

返回行数=1

## SQL

```sql
SELECT 'two_vector_index_task_rows', CAST(COUNT(*) AS CHAR) FROM two_vector_index_task;
```

|two_vector_index_task_rows|CAST(COUNT(*) AS CHAR)|
|---|---|
|two_vector_index_task_rows|3|

返回行数=1

## SQL

```sql
SELECT 'mainline_step_columns', CAST(COUNT(*) AS CHAR) FROM information_schema.columns WHERE table_schema='ai_db' AND table_name='two_mainline_step';
```

|mainline_step_columns|CAST(COUNT(*) AS CHAR)|
|---|---|
|mainline_step_columns|14|

返回行数=1

## SQL

```sql
SELECT 'mainline_step_indexes', CAST(COUNT(DISTINCT index_name) AS CHAR) FROM information_schema.statistics WHERE table_schema='ai_db' AND table_name='two_mainline_step';
```

|mainline_step_indexes|CAST(COUNT(DISTINCT index_name) AS CHAR)|
|---|---|
|mainline_step_indexes|5|

返回行数=1

