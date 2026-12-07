package dev.nikman.inventorytweaks.container;

import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Pure geometry, color tinting, and hit-testing helpers for floating and pinned container panels.
 */
public final class ContainerPanelLayout {
	public static final int PANEL_WIDTH = 176;
	public static final int PANEL_HEIGHT = 78;
	public static final int TOP_SLICE_HEIGHT = 71;
	public static final int BOTTOM_SLICE_V = 160;
	public static final int BOTTOM_SLICE_HEIGHT = 7;

	public static final int TITLE_X = 8;
	public static final int TITLE_Y = 6;
	public static final int SLOT_ORIGIN_X = 8;
	public static final int SLOT_ORIGIN_Y = 18;
	public static final int SLOT_SPACING = 18;
	public static final int COLS = 9;
	public static final int ROWS = 3;
	public static final int SLOT_COUNT = COLS * ROWS;

	private static final int EDGE_MARGIN = 4;
	private static final int UNDYED_SHULKER_RGB = 0x976797;

	private ContainerPanelLayout() {
	}

	public record Rect(int x, int y, int width, int height) {
		public boolean contains(double px, double py) {
			return px >= this.x && px < this.x + this.width && py >= this.y && py < this.y + this.height;
		}

		public boolean intersects(Rect other) {
			return this.x < other.x + other.width
					&& this.x + this.width > other.x
					&& this.y < other.y + other.height
					&& this.y + this.height > other.y;
		}
	}

	/**
	 * Places a floating hover preview panel cleanly alongside the hovered slot and vanilla tooltip
	 * while staying inside screen bounds and avoiding covering the hovered slot itself.
	 */
	public static Rect placePreview(
			int slotScreenX,
			int slotScreenY,
			int mouseX,
			int mouseY,
			int screenWidth,
			int screenHeight,
			List<Rect> existingPinned
	) {
		int centeredX = clamp(slotScreenX + 8 - PANEL_WIDTH / 2, EDGE_MARGIN, Math.max(EDGE_MARGIN, screenWidth - PANEL_WIDTH - EDGE_MARGIN));
		int aboveY = Math.min(slotScreenY, mouseY - 12) - PANEL_HEIGHT - 6;
		int belowY = Math.max(slotScreenY + 18, mouseY + 14) + 4;
		int leftX = slotScreenX - PANEL_WIDTH - 8;
		int rightX = slotScreenX + 24;
		int alignedY = clamp(slotScreenY - PANEL_HEIGHT / 2 + 8, EDGE_MARGIN, Math.max(EDGE_MARGIN, screenHeight - PANEL_HEIGHT - EDGE_MARGIN));

		Rect hoveredSlotRect = new Rect(slotScreenX - 1, slotScreenY - 1, 18, 18);

		// Prefer above cursor/slot (completely clear of vanilla tooltip which expands right & down),
		// then below, then left, then right.
		List<Rect> candidates = List.of(
				new Rect(centeredX, aboveY, PANEL_WIDTH, PANEL_HEIGHT),
				new Rect(centeredX, belowY, PANEL_WIDTH, PANEL_HEIGHT),
				new Rect(leftX, alignedY, PANEL_WIDTH, PANEL_HEIGHT),
				new Rect(rightX, alignedY, PANEL_WIDTH, PANEL_HEIGHT)
		);

		Rect bestFallback = null;
		for (Rect candidate : candidates) {
			boolean fitsOnScreen = candidate.x() >= EDGE_MARGIN
					&& candidate.y() >= EDGE_MARGIN
					&& candidate.x() + candidate.width() <= screenWidth - EDGE_MARGIN
					&& candidate.y() + candidate.height() <= screenHeight - EDGE_MARGIN;
			if (!fitsOnScreen || candidate.intersects(hoveredSlotRect)) {
				continue;
			}
			boolean overlapsPinned = false;
			for (Rect pinned : existingPinned) {
				if (candidate.intersects(pinned)) {
					overlapsPinned = true;
					break;
				}
			}
			if (!overlapsPinned) {
				return candidate;
			}
			if (bestFallback == null) {
				bestFallback = candidate;
			}
		}

		if (bestFallback != null) {
			return bestFallback;
		}

		int clampedY = clamp(
				aboveY >= EDGE_MARGIN ? aboveY : belowY,
				EDGE_MARGIN,
				Math.max(EDGE_MARGIN, screenHeight - PANEL_HEIGHT - EDGE_MARGIN)
		);
		return new Rect(centeredX, clampedY, PANEL_WIDTH, PANEL_HEIGHT);
	}

	/**
	 * Returns the slot index (0..26) under {@code (mouseX, mouseY)} inside {@code panel}, or -1 if none.
	 */
	public static int slotIndexAt(Rect panel, double mouseX, double mouseY) {
		double relX = mouseX - (panel.x() + SLOT_ORIGIN_X);
		double relY = mouseY - (panel.y() + SLOT_ORIGIN_Y);
		if (relX < -1 || relY < -1 || relX >= COLS * SLOT_SPACING - 1 || relY >= ROWS * SLOT_SPACING - 1) {
			return -1;
		}
		int col = (int) Math.floor((relX + 1) / SLOT_SPACING);
		int row = (int) Math.floor((relY + 1) / SLOT_SPACING);
		if (col < 0 || col >= COLS || row < 0 || row >= ROWS) {
			return -1;
		}
		double inSlotX = relX - col * SLOT_SPACING;
		double inSlotY = relY - row * SLOT_SPACING;
		if (inSlotX < -1 || inSlotX >= 17 || inSlotY < -1 || inSlotY >= 17) {
			return -1;
		}
		return row * COLS + col;
	}

	public static int slotScreenX(Rect panel, int slotIndex) {
		return panel.x() + SLOT_ORIGIN_X + (slotIndex % COLS) * SLOT_SPACING;
	}

	public static int slotScreenY(Rect panel, int slotIndex) {
		return panel.y() + SLOT_ORIGIN_Y + (slotIndex / COLS) * SLOT_SPACING;
	}

	/**
	 * Computes a legible ARGB GUI tint for a Shulker Box (blended softly with white so vanilla slot
	 * bevels remain crisp even for dark dyes like Black or Blue).
	 */
	public static int shulkerTintColor(@Nullable Integer dyeTextureDiffuseColor) {
		int rgb = dyeTextureDiffuseColor != null ? (dyeTextureDiffuseColor & 0x00FFFFFF) : UNDYED_SHULKER_RGB;
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;
		// Blend 52% dye color + 48% white for vibrant color identity with legible slot borders and dark title text.
		int outR = Math.min(255, (r * 52 + 255 * 48) / 100);
		int outG = Math.min(255, (g * 52 + 255 * 48) / 100);
		int outB = Math.min(255, (b * 52 + 255 * 48) / 100);
		return 0xFF000000 | (outR << 16) | (outG << 8) | outB;
	}

	public static boolean isDarkColor(int argb) {
		int r = (argb >> 16) & 0xFF;
		int g = (argb >> 8) & 0xFF;
		int b = argb & 0xFF;
		int luma = (r * 299 + g * 587 + b * 114) / 1000;
		return luma < 150;
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}
}
