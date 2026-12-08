-- 教学白板视频直播和回放（MySQL 8+）。在应用启动前执行。
-- 视频内容保存在私有 EDU_WHITEBOARD_VIDEO_STORAGE_DIR；数据库只保存索引和状态。

CREATE TABLE IF NOT EXISTS `edu_whiteboard_video` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant_id` bigint NOT NULL DEFAULT '0',
  `session_id` bigint NOT NULL COMMENT '课堂白板会话编号',
  `whiteboard_id` bigint NOT NULL COMMENT '教学白板编号',
  `owner_user_id` bigint NOT NULL COMMENT '发起直播的账号',
  `start_nonce` varchar(43) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '开始请求的重试标识',
  `status` varchar(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'LIVE/PROCESSING/READY/FAILED',
  `mime_type` varchar(120) NOT NULL,
  `chunk_count` int NOT NULL DEFAULT '0',
  `byte_count` bigint NOT NULL DEFAULT '0',
  `qualities` varchar(32) NOT NULL DEFAULT '' COMMENT '已生成的 MP4 视频高度，以逗号分隔',
  `live_index_state` varchar(512) DEFAULT NULL COMMENT '连续 WebM 流的增量索引状态',
  `live_start_index` int DEFAULT NULL,
  `live_start_offset` int DEFAULT NULL,
  `started_at` datetime(3) NOT NULL COMMENT 'UTC',
  `last_upload_at` datetime(3) NOT NULL COMMENT 'UTC',
  `finished_at` datetime(3) DEFAULT NULL COMMENT 'UTC',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_whiteboard_video_start` (`tenant_id`,`session_id`,`start_nonce`),
  KEY `idx_whiteboard_video_session` (`tenant_id`,`session_id`,`id`),
  KEY `idx_whiteboard_video_board` (`tenant_id`,`whiteboard_id`,`status`,`id`),
  KEY `idx_whiteboard_video_work` (`tenant_id`,`status`,`last_upload_at`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学白板视频';

CREATE TABLE IF NOT EXISTS `edu_whiteboard_video_chunk` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant_id` bigint NOT NULL DEFAULT '0',
  `recording_id` bigint NOT NULL COMMENT '教学白板视频编号',
  `chunk_index` int NOT NULL,
  `byte_offset` bigint NOT NULL,
  `byte_length` int NOT NULL,
  `sha256` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_whiteboard_video_chunk` (`tenant_id`,`recording_id`,`chunk_index`),
  KEY `idx_whiteboard_video_chunk_offset` (`tenant_id`,`recording_id`,`byte_offset`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学白板视频上传分片索引';
