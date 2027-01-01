-- Execute ONE TIME as MySQL administrator on your local MySQL 8.0.45.
-- Replace BOTH placeholders with distinct, locally generated passwords.
-- Do not commit the filled copy. Do not use an existing Rental schema.
CREATE DATABASE toolstore_dev CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE toolstore_test CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE USER 'toolstore_dev'@'localhost' IDENTIFIED BY 'REPLACE_DEV_PASSWORD';
CREATE USER 'toolstore_test'@'localhost' IDENTIFIED BY 'REPLACE_TEST_PASSWORD';

GRANT ALL PRIVILEGES ON toolstore_dev.* TO 'toolstore_dev'@'localhost';
GRANT ALL PRIVILEGES ON toolstore_test.* TO 'toolstore_test'@'localhost';
