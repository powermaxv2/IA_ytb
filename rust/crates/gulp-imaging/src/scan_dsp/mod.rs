//! Document scanner DSP & PDF layout planning, mirroring `core/scan/`.
//!
//! Includes page quad geometry & 4-point projective homography ([`geometry`]),
//! Otsu/4-connected document corner detection ([`detector`]), ARGB enhancement &
//! Bradley adaptive B&W filtering ([`filter`]), and PDF page placement / ordering ([`plan`]).

pub mod detector;
pub mod filter;
pub mod geometry;
pub mod plan;

pub use detector::{detect, detect_argb, otsu, WORK_SIDE};
pub use filter::{apply, levels, luma, ScanFilter};
pub use geometry::{
    apply_homography, normalize_rotation, output_size, rotated, solve_homography, Pt, Quad,
    MAX_OUTPUT_SIDE,
};
pub use plan::{
    default_name, estimate, file_name, move_page, place, target_pixels, PageSize, Placement,
    ScanQuality, FIT_WIDTH, MARGIN, MAX_PAGES,
};
