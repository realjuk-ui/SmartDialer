-- Generated from the Room v1 schema. Room JSON is the migration authority.

PRAGMA foreign_keys = ON;

BEGIN;

CREATE TABLE IF NOT EXISTS `calls` (`id` TEXT NOT NULL, `systemCallId` INTEGER, `contactLookupKey` TEXT, `displayName` TEXT, `normalizedNumber` TEXT, `startedAtMs` INTEGER, `durationMs` INTEGER, `direction` TEXT NOT NULL, `simAccountId` TEXT, `media` TEXT NOT NULL, `source` TEXT NOT NULL, `confidence` TEXT NOT NULL, `emergency` INTEGER, `revision` INTEGER NOT NULL, PRIMARY KEY(`id`));

CREATE UNIQUE INDEX IF NOT EXISTS `index_calls_systemCallId` ON `calls` (`systemCallId`);

CREATE INDEX IF NOT EXISTS `index_calls_normalizedNumber` ON `calls` (`normalizedNumber`);

CREATE INDEX IF NOT EXISTS `index_calls_startedAtMs` ON `calls` (`startedAtMs`);

CREATE TABLE IF NOT EXISTS `recordings` (`id` TEXT NOT NULL, `callId` TEXT, `uri` TEXT NOT NULL, `originalName` TEXT NOT NULL, `sha256` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, `mimeType` TEXT, `durationMs` INTEGER, `channels` TEXT NOT NULL, `quality` TEXT NOT NULL, `state` TEXT NOT NULL, `importedAtMs` INTEGER NOT NULL, `trashAtMs` INTEGER, `revision` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`callId`) REFERENCES `calls`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT );

CREATE INDEX IF NOT EXISTS `index_recordings_callId` ON `recordings` (`callId`);

CREATE UNIQUE INDEX IF NOT EXISTS `index_recordings_sha256` ON `recordings` (`sha256`);

CREATE INDEX IF NOT EXISTS `index_recordings_importedAtMs` ON `recordings` (`importedAtMs`);

CREATE TABLE IF NOT EXISTS `call_links` (`restoredCallId` TEXT NOT NULL, `systemCallId` TEXT NOT NULL, `confidence` TEXT NOT NULL, `evidence` TEXT, PRIMARY KEY(`restoredCallId`, `systemCallId`), FOREIGN KEY(`restoredCallId`) REFERENCES `calls`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`systemCallId`) REFERENCES `calls`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT );

CREATE INDEX IF NOT EXISTS `index_call_links_systemCallId` ON `call_links` (`systemCallId`);

CREATE TABLE IF NOT EXISTS `transcripts` (`id` TEXT NOT NULL, `recordingId` TEXT NOT NULL, `version` INTEGER NOT NULL, `language` TEXT NOT NULL, `engine` TEXT NOT NULL, `engineVersion` TEXT NOT NULL, `kind` TEXT NOT NULL, `sourceTranscriptId` TEXT, `text` TEXT NOT NULL, `state` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`recordingId`) REFERENCES `recordings`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`sourceTranscriptId`) REFERENCES `transcripts`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT );

CREATE UNIQUE INDEX IF NOT EXISTS `index_transcripts_recordingId_version` ON `transcripts` (`recordingId`, `version`);

CREATE INDEX IF NOT EXISTS `index_transcripts_sourceTranscriptId` ON `transcripts` (`sourceTranscriptId`);

CREATE TABLE IF NOT EXISTS `segments` (`transcriptId` TEXT NOT NULL, `ordinal` INTEGER NOT NULL, `text` TEXT NOT NULL, `startMs` INTEGER, `endMs` INTEGER, `speaker` TEXT, PRIMARY KEY(`transcriptId`, `ordinal`), FOREIGN KEY(`transcriptId`) REFERENCES `transcripts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE );

CREATE TABLE IF NOT EXISTS `summaries` (`id` TEXT NOT NULL, `transcriptId` TEXT NOT NULL, `sourceVersion` INTEGER NOT NULL, `model` TEXT NOT NULL, `modelVersion` TEXT NOT NULL, `type` TEXT NOT NULL, `resultJson` TEXT NOT NULL, `editedJson` TEXT, `state` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`transcriptId`) REFERENCES `transcripts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE );

CREATE INDEX IF NOT EXISTS `index_summaries_transcriptId` ON `summaries` (`transcriptId`);

CREATE TABLE IF NOT EXISTS `tasks` (`id` TEXT NOT NULL, `summaryId` TEXT NOT NULL, `text` TEXT NOT NULL, `assignee` TEXT, `dueIso` TEXT, `evidenceJson` TEXT NOT NULL, `done` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`summaryId`) REFERENCES `summaries`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE );

CREATE INDEX IF NOT EXISTS `index_tasks_summaryId` ON `tasks` (`summaryId`);

CREATE TABLE IF NOT EXISTS `import_batches` (`id` TEXT NOT NULL, `state` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, `errorCode` TEXT, PRIMARY KEY(`id`));

CREATE TABLE IF NOT EXISTS `import_items` (`batchId` TEXT NOT NULL, `ordinal` INTEGER NOT NULL, `sourceUri` TEXT NOT NULL, `sha256` TEXT NOT NULL, `recordingId` TEXT, `createdRecording` INTEGER NOT NULL, `createdCallId` TEXT, `evidence` TEXT, `errorCode` TEXT, PRIMARY KEY(`batchId`, `ordinal`), FOREIGN KEY(`batchId`) REFERENCES `import_batches`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`recordingId`) REFERENCES `recordings`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL );

CREATE INDEX IF NOT EXISTS `index_import_items_recordingId` ON `import_items` (`recordingId`);

CREATE TABLE IF NOT EXISTS `jobs` (`id` TEXT NOT NULL, `recordingId` TEXT NOT NULL, `kind` TEXT NOT NULL, `inputVersion` TEXT NOT NULL, `state` TEXT NOT NULL, `attempts` INTEGER NOT NULL, `progress` INTEGER NOT NULL, `reason` TEXT, `leaseToken` TEXT, `leaseUntilMs` INTEGER, `createdAtMs` INTEGER NOT NULL, `bulk` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`recordingId`) REFERENCES `recordings`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE );

CREATE UNIQUE INDEX IF NOT EXISTS `index_jobs_recordingId_kind_inputVersion` ON `jobs` (`recordingId`, `kind`, `inputVersion`);

CREATE INDEX IF NOT EXISTS `index_jobs_state_createdAtMs` ON `jobs` (`state`, `createdAtMs`);

CREATE TABLE IF NOT EXISTS `settings` (`key` TEXT NOT NULL, `valueJson` TEXT NOT NULL, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`key`));

CREATE TABLE IF NOT EXISTS `speed_dials` (`slot` INTEGER NOT NULL, `contactLookupKey` TEXT, `normalizedNumber` TEXT NOT NULL, `confirmBeforeCall` INTEGER NOT NULL, PRIMARY KEY(`slot`));

CREATE TABLE IF NOT EXISTS `block_rules` (`id` TEXT NOT NULL, `type` TEXT NOT NULL, `pattern` TEXT NOT NULL, `enabled` INTEGER NOT NULL, `createdAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`));

CREATE UNIQUE INDEX IF NOT EXISTS `index_block_rules_type_pattern` ON `block_rules` (`type`, `pattern`);

COMMIT;
