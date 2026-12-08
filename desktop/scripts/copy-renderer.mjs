import { cpSync, mkdirSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const currentDir = path.dirname(fileURLToPath(import.meta.url));
const sourceDir = path.join(currentDir, '..', 'src', 'renderer');
const targetDir = path.join(currentDir, '..', 'dist', 'renderer');

mkdirSync(targetDir, { recursive: true });
cpSync(sourceDir, targetDir, { recursive: true });
