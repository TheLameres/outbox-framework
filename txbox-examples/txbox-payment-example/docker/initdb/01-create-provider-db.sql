-- Выполняется entrypoint'ом PostgreSQL только на пустом volume.
-- Первая база (payment) уже создана через POSTGRES_DB; схемы обеих баз
-- мигрирует Liquibase соответствующего приложения при старте.
CREATE DATABASE payment_provider OWNER payment;
