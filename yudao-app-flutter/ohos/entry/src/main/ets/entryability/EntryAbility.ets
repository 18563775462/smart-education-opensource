
import { AbilityConstant, Want, wantAgent, wantConstant } from '@kit.AbilityKit';
import { fileIo, fileUri } from '@kit.CoreFileKit';
import { hiAppEvent } from '@kit.PerformanceAnalysisKit';
import { camera, cameraPicker } from '@kit.CameraKit';
import { notificationManager } from '@kit.NotificationKit';
import { FlutterAbility, FlutterEngine, MethodCall, MethodChannel, MethodResult } from '@ohos/flutter_ohos';
import { GeneratedPluginRegistrant } from '../plugins/GeneratedPluginRegistrant';

export default class EntryAbility extends FlutterAbility {
  private channel?: MethodChannel;
  private pendingTap?: string;
  private lastExitReason?: string;
  private readonly faultWatcher: hiAppEvent.Watcher = {
    name: 'educationFaults',
    appEventFilters: [{ domain: hiAppEvent.domain.OS, names: [hiAppEvent.event.APP_FREEZE, hiAppEvent.event.APP_CRASH] }],
    onReceive: (_, groups) => {
      for (const group of groups) {
        this.lastExitReason = group.name === hiAppEvent.event.APP_FREEZE ? 'hang' : 'crash';
      }
    },
  };

  onCreate(want: Want, params: AbilityConstant.LaunchParam): void {
    this.captureNotification(want);
    if (params.lastExitReason === AbilityConstant.LastExitReason.APP_FREEZE) this.lastExitReason = 'hang';
    if (params.lastExitReason === AbilityConstant.LastExitReason.CPP_CRASH ||
        params.lastExitReason === AbilityConstant.LastExitReason.JS_ERROR) this.lastExitReason = 'crash';
    super.onCreate(want, params);
    try { hiAppEvent.addWatcher(this.faultWatcher); } catch (_) { /* Optional diagnostics. */ }
  }

  onNewWant(want: Want, params: AbilityConstant.LaunchParam): void {
    super.onNewWant(want, params);
    this.captureNotification(want);
    const payload = this.pendingTap;
    if (!payload) return;
    this.channel?.invokeMethod('onNotificationTap', payload, {
      success: (value: Object) => { if (value === true && this.pendingTap === payload) this.pendingTap = undefined; },
      error: () => {},
      notImplemented: () => {},
    });
  }

  onDestroy(): void {
    try { hiAppEvent.removeWatcher(this.faultWatcher); } catch (_) { /* Optional diagnostics. */ }
    this.channel?.setMethodCallHandler(null);
    super.onDestroy();
  }

  configureFlutterEngine(flutterEngine: FlutterEngine) {
    super.configureFlutterEngine(flutterEngine);
    GeneratedPluginRegistrant.registerWith(flutterEngine);
    this.channel = new MethodChannel(flutterEngine.dartExecutor, 'cn.iocoder.yudao.education/appRetain');
    this.channel.setMethodCallHandler({
      onMethodCall: (call, result) => { this.handlePlatformCall(call, result); },
    });
  }

  private captureNotification(want: Want): void {
    const payload = want.parameters?.['notificationPayload'];
    if (typeof payload === 'string' && payload.length <= 128) this.pendingTap = payload;
  }

  private async handlePlatformCall(call: MethodCall, result: MethodResult): Promise<void> {
    try {
      switch (call.method) {
        case 'consumeLastExitReason':
          result.success(this.lastExitReason ?? null);
          this.lastExitReason = undefined;
          break;
        case 'consumePendingNotificationTap':
          result.success(this.pendingTap ?? null);
          this.pendingTap = undefined;
          break;
        case 'requestNotificationPermission':
          await notificationManager.requestEnableNotification(this.context);
          result.success(true);
          break;
        case 'showNotification':
          await this.showNotification(call);
          result.success(true);
          break;
        case 'openFilePath':
          await this.openFile(call.argument('path') as string);
          result.success(true);
          break;
        case 'openWebsite': {
          const uri = call.args as string;
          if (!uri.startsWith('https://') && !uri.startsWith('http://')) throw new Error('Invalid URL');
          await this.context.startAbility({ action: 'ohos.want.action.viewData', uri,
            entities: ['entity.system.browsable'] });
          result.success(true);
          break;
        }
        case 'capturePhotoPath':
          result.success(await this.capturePhoto());
          break;
        default:
          result.notImplemented();
      }
    } catch (_) {
      result.error('platform_unavailable', '系统能力暂不可用', null);
    }
  }

  private async showNotification(call: MethodCall): Promise<void> {
    const id = call.argument('id') as number;
    const agent = await wantAgent.getWantAgent({
      wants: [{ bundleName: this.context.abilityInfo.bundleName, abilityName: this.context.abilityInfo.name,
        parameters: { notificationPayload: (call.argument('payload') as string) ?? '' } }],
      actionType: wantAgent.OperationType.START_ABILITY,
      requestCode: id,
      actionFlags: [wantAgent.WantAgentFlags.UPDATE_PRESENT_FLAG],
    });
    await notificationManager.publish({
      id,
      content: {
        notificationContentType: notificationManager.ContentType.NOTIFICATION_CONTENT_BASIC_TEXT,
        normal: { title: call.argument('title') as string, text: call.argument('body') as string },
      },
      wantAgent: agent,
    });
  }

  private async openFile(path: string): Promise<void> {
    if (!path || !path.startsWith(this.context.cacheDir + '/')) throw new Error('Invalid file path');
    await this.context.startAbility({
      action: 'ohos.want.action.viewData',
      uri: fileUri.getUriFromPath(path),
      flags: wantConstant.Flags.FLAG_AUTH_READ_URI_PERMISSION,
    });
  }

  private async capturePhoto(): Promise<string | null> {
    const path = `${this.context.cacheDir}/edu-photo-${Date.now()}.jpg`;
    const file = await fileIo.open(path, fileIo.OpenMode.CREATE | fileIo.OpenMode.READ_WRITE);
    await fileIo.close(file);
    let saved = false;
    try {
      const picked = await cameraPicker.pick(this.context, [cameraPicker.PickerMediaType.PHOTO], {
        cameraPosition: camera.CameraPosition.CAMERA_POSITION_BACK,
        saveUri: fileUri.getUriFromPath(path),
      });
      saved = picked.resultCode === 0 && !!picked.resultUri;
      return saved ? path : null;
    } finally {
      if (!saved) await fileIo.unlink(path).catch(() => {});
    }
  }
}
