-- INERT TEMPLATE. No login secrets. DBA only after inventory and change approval.
-- Confirm the approved server and database in the SSMS connection bar before EACH batch.
-- Copy one line from inside the comment at a time, replacing both bracketed names
-- with the same approved new SQL login identifier. Never use the legacy names.
-- Send as a single statement in its own batch. No dynamic SQL. No GO inside selections.
/*
CREATE USER [REPLACE_E] FROM LOGIN [REPLACE_E] WITH DEFAULT_SCHEMA=dbo;

CREATE USER [REPLACE_F] FROM LOGIN [REPLACE_F] WITH DEFAULT_SCHEMA=dbo;
*/
-- Stop on any error. Inventory and validate both independent SIDs before 03.
