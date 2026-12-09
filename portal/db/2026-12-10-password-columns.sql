-- The password columns wide enough for a hash (PasswordUtil: "pbkdf2$...", 83 characters; 100 needed), docs/Portal安全与性能改造说明.md S3.
-- Run BEFORE the new Portal (or restart Portal after it): Portal turns hashing on at start only when both columns are
-- at least 100 wide (PasswordColumnConfig); until then passwords stay in plain text, as before.
--
-- 1. Look at the columns now:
SELECT TABLE_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, COLUMN_COMMENT
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('admin_info', 'user_info') AND COLUMN_NAME = 'password';

-- 2. These print the ALTER of each column narrower than 128, keeping its NULL / NOT NULL, default and comment; run what
--    they print (an ALTER of a VARCHAR wider is in place in MySQL 5.7+ when the length bytes do not change, otherwise
--    the table is copied: admin_info and user_info are small).
SELECT CONCAT('ALTER TABLE `', TABLE_NAME, '` MODIFY `password` VARCHAR(128)',
              IF(CHARACTER_SET_NAME IS NULL, '', CONCAT(' CHARACTER SET ', CHARACTER_SET_NAME, ' COLLATE ', COLLATION_NAME)),
              IF(IS_NULLABLE = 'NO', ' NOT NULL', ' NULL'),
              IF(COLUMN_DEFAULT IS NULL, '', CONCAT(' DEFAULT ', QUOTE(COLUMN_DEFAULT))),
              IF(COLUMN_COMMENT = '', '', CONCAT(' COMMENT ', QUOTE(COLUMN_COMMENT))),
              ';') AS alter_statement
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('admin_info', 'user_info') AND COLUMN_NAME = 'password'
   AND (CHARACTER_MAXIMUM_LENGTH IS NULL OR CHARACTER_MAXIMUM_LENGTH < 128);

-- 3. After Portal starts its log says "password hashing on". The passwords are hashed one by one as their owners log
--    in (or reset them); to see how far it is:
-- SELECT 'admin_info' AS t, SUM(password LIKE 'pbkdf2$%') AS hashed, COUNT(*) AS total FROM admin_info
-- UNION ALL SELECT 'user_info', SUM(password LIKE 'pbkdf2$%'), COUNT(*) FROM user_info;
--
-- Back: the column may stay 128 wide. Going back to an old Portal after passwords were hashed: those accounts cannot log
-- in with the old code (it compares plain text); reset their passwords (forget password) after going back.
