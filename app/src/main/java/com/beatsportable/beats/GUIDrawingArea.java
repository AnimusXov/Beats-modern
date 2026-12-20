package com.beatsportable.beats;

import android.graphics.Bitmap;
import android.graphics.Canvas;

public abstract class GUIDrawingArea {
	/** Stores information required to convert times to pixel locations, and draw stuff. */

	
	//public abstract Canvas getCanvas();
	
	public abstract int timeToY(float time); //converts a time to a y coordinate
	public abstract int pitchToX(int pitch); //converts a pitch to an x coordinate
	//given coordinates are the (0,0) coord of a 64x64 block
	
	public abstract Bitmap getBitmap(String rsrc, int width, int height); //retreive a bitmap by resource id
	public abstract void clearBitmaps(); //clear bitmap cache. grr garbage collector
	
	/*
	 * Android 9+ throws on Canvas.clipRect(..., Region.Op.REPLACE), which the original
	 * code used to swap clipping regions. The same effect is kept by saving the canvas
	 * before each clip and restoring to that save before the next one.
	 */
	private Canvas clipCanvas = null;
	private int clipSaveCount = 0;
	
	//call at the start of every frame
	public void beginFrame(Canvas canvas) {
		clipCanvas = canvas;
		clipSaveCount = 0;
	}
	
	//call at the end of every frame, drops any clip still in place
	public void endFrame(Canvas canvas) {
		if (clipCanvas == canvas && clipSaveCount > 0) {
			canvas.restoreToCount(clipSaveCount);
		}
		clipCanvas = null;
		clipSaveCount = 0;
	}
	
	//replace the current clipping region (including any clipPath) with the given rectangle
	protected void replaceClip(Canvas canvas, int left, int top, int right, int bottom) {
		if (clipCanvas == canvas && clipSaveCount > 0) {
			canvas.restoreToCount(clipSaveCount);
		}
		clipCanvas = canvas;
		clipSaveCount = canvas.save();
		canvas.clipRect(left, top, right, bottom);
	}
	
	//replace the current clipping region with the entire screen
	public abstract void setClip_screen(Canvas canvas);
	//replace the current clipping region with the area available for arrows
	public abstract void setClip_arrowSpace(Canvas canvas);
}
