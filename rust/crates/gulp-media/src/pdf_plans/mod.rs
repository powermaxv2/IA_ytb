//! Pure PDF planning modules: page assembly/splitting (`JoinPlan`),
//! page range parsing and rasterization (`PdfImagesPlan`), and
//! signature geometry / affine PDF transforms (`SignPlan`).

pub mod join_plan;
pub mod pdf_images_plan;
pub mod sign_plan;

pub use join_plan::*;
pub use pdf_images_plan::*;
pub use sign_plan::*;
