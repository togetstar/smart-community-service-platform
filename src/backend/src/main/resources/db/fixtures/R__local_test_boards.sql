-- Only applied to the local/test profile. Demo databases use db/migration only.
INSERT INTO board (id, name, status, sort_order)
VALUES (12, '问答', 'ACTIVE', 1), (13, '闲聊', 'ACTIVE', 2), (14, '历史', 'DISABLED', 3)
ON DUPLICATE KEY UPDATE id = board.id;
