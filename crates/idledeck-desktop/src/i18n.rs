//! Lightweight English (default) / Bahasa Indonesia localization helper.

use idledeck_core::config::Language;

#[inline]
pub fn tr(lang: Language, en: &'static str, id: &'static str) -> &'static str {
    match lang {
        Language::En => en,
        Language::Id => id,
    }
}
