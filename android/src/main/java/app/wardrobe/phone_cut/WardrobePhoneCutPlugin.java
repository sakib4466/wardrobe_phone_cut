package app.wardrobe.phone_cut;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import io.flutter.embedding.engine.plugins.FlutterPlugin;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Channel 'wardrobe/phone_cut', method 'mask', args {jpeg: byte[]}; the same answer as on iOS. Works on its own thread,
 * one call at a time (a second call answers {ok:false, code:'busy'}). No files, no logging.
 */
public class WardrobePhoneCutPlugin implements FlutterPlugin, MethodChannel.MethodCallHandler {
  private static final AtomicBoolean running = new AtomicBoolean(false);
  private final Handler main = new Handler(Looper.getMainLooper());
  private MethodChannel channel;
  private Context context;

  @Override public void onAttachedToEngine(FlutterPluginBinding b) {
    context = b.getApplicationContext();
    channel = new MethodChannel(b.getBinaryMessenger(), "wardrobe/phone_cut");
    channel.setMethodCallHandler(this);
  }

  @Override public void onDetachedFromEngine(FlutterPluginBinding b) {
    if (channel != null) channel.setMethodCallHandler(null);
    channel = null;
  }

  @Override public void onMethodCall(MethodCall call, MethodChannel.Result result) {
    if (!"mask".equals(call.method)) {
      result.notImplemented();
      return;
    }
    Object jpeg = call.arguments instanceof Map ? ((Map<?, ?>) call.arguments).get("jpeg") : null;
    if (!(jpeg instanceof byte[])) {
      result.success(PhoneCutCore.fail("decode"));
      return;
    }
    if (!running.compareAndSet(false, true)) {
      result.success(PhoneCutCore.fail("busy"));
      return;
    }
    final byte[] bytes = (byte[]) jpeg;
    final Context c = context;
    new Thread(() -> {
      Map<String, Object> answer;
      try {
        answer = PhoneCutCore.mask(c, bytes);
      } catch (Throwable t) {
        answer = PhoneCutCore.fail("vision_error");
      } finally {
        running.set(false);
      }
      final Map<String, Object> a = answer;
      main.post(() -> result.success(a));
    }, "phone-cut").start();
  }
}
