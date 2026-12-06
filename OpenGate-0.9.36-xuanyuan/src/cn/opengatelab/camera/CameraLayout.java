package cn.opengatelab.camera;
import android.graphics.RectF;
/** Physical layout for both camera modes; grip only rotates the contents. */
final class CameraLayout {
 final RectF preview,top,info,parameters,zoom,dock;final float cx,cy,rearX,flipX,d;
 CameraLayout(float width, float height, float density, float leftInset, float topInset,
              float rightInset, float bottomInset, float prompterProgress) {
  d = density;
  float left = leftInset + 12 * d, right = width - rightInset - 12 * d;
  float bottom = height - bottomInset;
  cx = (left + right) / 2;
  rearX = (left + cx - 44 * d) / 2;
  flipX = (cx + 44 * d + right) / 2;
  float dockHalfHeight = 36 * d, gap = 2 * d;
  float latestDockCenter = bottom - 48 * d;

  float normalTop = topInset + 48 * d;
  float normalParameterHeight = 44 * d;
  float parameterHeight = normalParameterHeight + 4 * d * prompterProgress;
  float minimumInfoHeight = 44 * d;
  float preferredInfoHeight = minimumInfoHeight + 32 * d * prompterProgress;
  float controlsBottom = latestDockCenter - dockHalfHeight - gap;
  float imageBudget = controlsBottom - normalTop - normalParameterHeight - minimumInfoHeight;
  float fullHeight = width * 4f / 3f;
  // On compact displays, preserve the 3:4 framing and keep the capture controls reachable.
  float imageHeight = Math.min(fullHeight, Math.max(40 * d, imageBudget));
  float imageWidth = imageHeight == fullHeight ? width : imageHeight * .75f;
  float imageLeft = (width - imageWidth) / 2;
  float imageTop = normalTop * (1 - prompterProgress);
  preview = new RectF(imageLeft, imageTop, imageLeft + imageWidth, imageTop + imageHeight);

  float formatSlot = 46 * d * prompterProgress;
  float infoRoom = controlsBottom - preview.bottom - formatSlot - parameterHeight;
  float infoHeight = Math.max(minimumInfoHeight, Math.min(preferredInfoHeight, infoRoom));
  info = new RectF(left, preview.bottom, right, preview.bottom + infoHeight);
  float parameterTop = info.bottom + formatSlot;
  parameters = new RectF(left, parameterTop, right, parameterTop + parameterHeight);
  if (prompterProgress < .5f) {
   top = new RectF(left, topInset + 4 * d, right, topInset + 46 * d);
  } else {
   top = new RectF(left, info.bottom, right, parameterTop - 4 * d);
  }
  // Center the buttons between the parameters and the safe bottom area.
  float usableBottom = bottom - 28 * d;
  float middle = (parameters.bottom + usableBottom) / 2;
  float earliestDockCenter = parameters.bottom + gap + dockHalfHeight;
  cy = Math.min(latestDockCenter, Math.max(earliestDockCenter, middle));
  dock = new RectF(left, cy - dockHalfHeight, right, cy + dockHalfHeight);
  float zoomInset = Math.min(12 * d, preview.width() * .08f);
  // 变焦齿轮居中收窄到画面宽度的 62%；空闲时只显示常用倍数胶囊。
  float zoomHalf = Math.min((preview.width() - 2 * zoomInset) / 2f, preview.width() * .31f);
  zoom = new RectF(Math.max(left, preview.centerX() - zoomHalf),
          Math.max(preview.top + gap, preview.bottom - 52 * d),
          Math.min(right, preview.centerX() + zoomHalf), preview.bottom - gap);
 }
 RectF top(int index){float gap=5*d,bw=(top.width()-4*gap)/5;return new RectF(top.left+index*(bw+gap),top.top,top.left+index*(bw+gap)+bw,top.bottom);}
 RectF parameter(int index){float gap=4*d,bw=(parameters.width()-5*gap)/6;return new RectF(parameters.left+index*(bw+gap),parameters.top,parameters.left+index*(bw+gap)+bw,parameters.bottom);}
 RectF info(int index){float part=info.width()/3;return new RectF(info.left+index*part,info.top,info.left+(index+1)*part,info.bottom);}
 float[] dockPoints(){return new float[]{dock.left,dock.top,dock.right,dock.bottom,cx,cy,rearX,cy,flipX,cy};}
}
