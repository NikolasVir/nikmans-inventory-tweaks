package dev.nikman.inventorytweaks.container;

import dev.nikman.inventorytweaks.container.ContainerPanelLayout.Rect;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContainerPanelLayoutTest {

	@Test
	void previewPlacedAboveSlotWhenSpaceAvailableAndNeverCoversHoveredSlot() {
		int screenW = 480;
		int screenH = 270;
		int slotX = 200;
		int slotY = 180;
		Rect hoveredSlot = new Rect(slotX - 1, slotY - 1, 18, 18);

		Rect preview = ContainerPanelLayout.placePreview(slotX, slotY, slotX + 8, slotY + 8, screenW, screenH, List.of());

		assertTrue(preview.x() >= 4 && preview.x() + preview.width() <= screenW - 4);
		assertTrue(preview.y() >= 4 && preview.y() + preview.height() <= screenH - 4);
		assertTrue(preview.y() + preview.height() <= slotY);
		assertFalse(preview.intersects(hoveredSlot));
	}

	@Test
	void previewFlipsBelowNearTopEdgeAndStaysInBounds() {
		int screenW = 480;
		int screenH = 270;
		int slotX = 20;
		int slotY = 18;
		Rect hoveredSlot = new Rect(slotX - 1, slotY - 1, 18, 18);

		Rect preview = ContainerPanelLayout.placePreview(slotX, slotY, slotX + 8, slotY + 8, screenW, screenH, List.of());

		assertTrue(preview.x() >= 4 && preview.x() + preview.width() <= screenW - 4);
		assertTrue(preview.y() >= 4 && preview.y() + preview.height() <= screenH - 4);
		assertFalse(preview.intersects(hoveredSlot));
	}

	@Test
	void previewAvoidsExistingPinnedPanelWhenAlternateSideFits() {
		int screenW = 480;
		int screenH = 270;
		int slotX = 200;
		int slotY = 140;
		Rect blockingAbove = new Rect(120, 40, ContainerPanelLayout.PANEL_WIDTH, ContainerPanelLayout.PANEL_HEIGHT);

		Rect preview = ContainerPanelLayout.placePreview(slotX, slotY, slotX + 8, slotY + 8, screenW, screenH, List.of(blockingAbove));

		assertFalse(preview.intersects(blockingAbove));
		assertTrue(preview.y() >= slotY + 18);
	}

	@Test
	void slotHitTestingMapsAll27SlotsAccurately() {
		Rect panel = new Rect(100, 50, ContainerPanelLayout.PANEL_WIDTH, ContainerPanelLayout.PANEL_HEIGHT);

		for (int i = 0; i < ContainerPanelLayout.SLOT_COUNT; i++) {
			int cx = ContainerPanelLayout.slotScreenX(panel, i) + 8;
			int cy = ContainerPanelLayout.slotScreenY(panel, i) + 8;
			assertEquals(i, ContainerPanelLayout.slotIndexAt(panel, cx, cy), "slot " + i);
		}

		// Header and outside panel return -1.
		assertEquals(-1, ContainerPanelLayout.slotIndexAt(panel, panel.x() + 20, panel.y() + 6));
		assertEquals(-1, ContainerPanelLayout.slotIndexAt(panel, panel.x() - 5, panel.y() + 20));
	}

	@Test
	void shulkerTintColorProducesOpaqueReadableTints() {
		int undyed = ContainerPanelLayout.shulkerTintColor(null);
		int white = ContainerPanelLayout.shulkerTintColor(0xF9FFFE);
		int black = ContainerPanelLayout.shulkerTintColor(0x1D1D21);

		assertEquals(0xFF000000, undyed & 0xFF000000);
		assertFalse(ContainerPanelLayout.isDarkColor(white));
		assertTrue(ContainerPanelLayout.isDarkColor(black));
	}

	@Test
	void previewClampsWithinTinyScreenBoundsWhenNoCandidateFits() {
		int screenW = 190;
		int screenH = 90;
		Rect preview = ContainerPanelLayout.placePreview(90, 45, 98, 53, screenW, screenH, List.of());

		assertTrue(preview.x() >= 4 && preview.x() + preview.width() <= screenW - 4);
		assertTrue(preview.y() >= 4 && preview.y() + preview.height() <= screenH - 4);
	}

	@Test
	void previewFallsBackToNonHoveredCandidateWhenAllSidesOverlapPinned() {
		int screenW = 480;
		int screenH = 270;
		int slotX = 200;
		int slotY = 140;
		Rect hoveredSlot = new Rect(slotX - 1, slotY - 1, 18, 18);
		Rect bigBlocker = new Rect(0, 0, screenW, screenH);

		Rect preview = ContainerPanelLayout.placePreview(slotX, slotY, slotX + 8, slotY + 8, screenW, screenH, List.of(bigBlocker));

		assertFalse(preview.intersects(hoveredSlot));
		assertTrue(preview.x() >= 4 && preview.x() + preview.width() <= screenW - 4);
		assertTrue(preview.y() >= 4 && preview.y() + preview.height() <= screenH - 4);
	}
}
