-- Migración que corre en cada arranque, después de que Hibernate crea o actualiza las tablas
-- (spring.jpa.defer-datasource-initialization=true).
-- Hibernate guarda los enum como ENUM de MySQL y "ddl-auto=update" no modifica columnas que ya existen:
-- al agregar el estado CANCELADA hay que ampliar la lista a mano. Es idempotente: se puede ejecutar siempre.
ALTER TABLE solicitudes
    MODIFY COLUMN estado ENUM ('PENDIENTE', 'ASIGNADA', 'RETIRADA', 'FALLIDA', 'CANCELADA') NOT NULL;
