//! Animated WebP muxing, GIF timing reader, magic-wand background cutout, and WhatsApp sticker
//! pack rules, mirroring `core/sticker/`.

pub mod animated_webp;
pub mod cutout;
pub mod gif_info;
pub mod rules;

pub use animated_webp::{assemble, describe, parse, Chunk, Still};
pub use cutout::{apply as apply_cutout, close, mask, share, DEFAULT_TOLERANCE};
pub use gif_info::{read as read_gif_info, GifInfo};
pub use rules::{
    clamp, count_text, fits, frame_ms, is_asset_name, is_pack_id, kilo_text, margin, order,
    pack_id, pack_name, plan, sticker_file, subsample, to_source, StickerClip, StickerOutline,
    StickerShape, StickerStyle, StickerVariant, ANIMATED_LADDER, ANIMATED_MAX_BYTES, CLIP_CHOICES,
    DEFAULT_CLIP_MS, DEFAULT_EMOJI, DEFAULT_NAME, EMOJIS, MAX_ANIMATED_MS, MAX_STICKERS,
    MIN_FRAME_MS, MIN_STICKERS, NAME_MAX, PUBLISHER, SIZE, SOURCE_FPS, STATIC_MAX_BYTES,
    STATIC_QUALITIES, TRAY_FILE, TRAY_MAX_BYTES, TRAY_SIZE,
};
