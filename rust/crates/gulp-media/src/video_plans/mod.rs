//! Pure video planning: trim, split, speed, capture, GIF, slideshow.

pub mod capture;
pub mod gif;
pub mod slideshow;
pub mod speed;
pub mod split;
pub mod trim;

pub use capture::*;
pub use gif::*;
pub use slideshow::*;
pub use speed::*;
pub use split::*;
pub use trim::*;
