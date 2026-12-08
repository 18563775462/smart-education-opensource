import { app } from 'electron';
import path from 'node:path';

import type { createWindows } from './windows';

const PROTOCOL = 'edu-agent';

function registerProtocol(): void {
  if (!process.defaultApp) {
    app.setAsDefaultProtocolClient(PROTOCOL);
    return;
  }
  const entry = process.argv[1];
  if (entry) {
    app.setAsDefaultProtocolClient(PROTOCOL, process.execPath, [path.resolve(entry)]);
  }
}

function extractDeepLink(argv: string[]): string | undefined {
  return argv.find((arg) => arg.startsWith(`${PROTOCOL}://`));
}

export function registerDeepLinks(windows: ReturnType<typeof createWindows>): () => void {
  let pendingDeepLink: string | null = null;

  function handleDeepLink(value: string): void {
    if (!app.isReady()) {
      pendingDeepLink = value;
      return;
    }
    let parsed: URL;
    try {
      parsed = new URL(value);
    } catch {
      return;
    }
    if (parsed.protocol !== `${PROTOCOL}:`) {
      return;
    }
    const action = parsed.hostname || parsed.pathname.replace(/^\/+/, '');
    if (!['agent', 'chat', 'open'].includes(action)) {
      return;
    }
    const prompt = (parsed.searchParams.get('prompt') ?? parsed.searchParams.get('q') ?? '')
      .trim()
      .slice(0, 4000);
    windows.showMainWindow();
    if (prompt) {
      windows.setPendingPrompt(prompt);
    }
  }

  registerProtocol();
  app.on('second-instance', (_event, argv) => {
    const link = extractDeepLink(argv);
    if (link) {
      handleDeepLink(link);
    }
    windows.showMainWindow();
  });
  app.on('open-url', (event, url) => {
    event.preventDefault();
    handleDeepLink(url);
  });

  return () => {
    const pending = pendingDeepLink;
    pendingDeepLink = null;
    if (pending) {
      handleDeepLink(pending);
    }
    const initialLink = extractDeepLink(process.argv);
    if (initialLink) {
      handleDeepLink(initialLink);
    }
  };
}
