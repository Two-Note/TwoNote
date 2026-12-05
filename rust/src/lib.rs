#![forbid(unsafe_code)]

use std::sync::{Arc, RwLock};
use yrs::{
    updates::decoder::Decode, updates::encoder::Encode, Doc, GetString, Map, MapRef, ReadTxn,
    StateVector, Text, TextRef, Transact, Update,
};

uniffi::setup_scaffolding!();

/// Errors returned by Yrs CRDT operations across UniFFI.
#[derive(Debug, uniffi::Error)]
pub enum YrsError {
    LockPoisoned,
    InvalidUpdate { reason: String },
    ApplyUpdateFailed { reason: String },
    InvalidStateVector { reason: String },
}

impl std::fmt::Display for YrsError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            YrsError::LockPoisoned => write!(f, "document lock poisoned"),
            YrsError::InvalidUpdate { reason } => write!(f, "invalid update bytes: {reason}"),
            YrsError::ApplyUpdateFailed { reason } => write!(f, "failed to apply update: {reason}"),
            YrsError::InvalidStateVector { reason } => write!(f, "invalid state vector: {reason}"),
        }
    }
}

impl std::error::Error for YrsError {}

// ── YDoc ────────────────────────────────────────────────────────────────────

/// A Yrs `Doc` — the root collaborative document.
#[derive(uniffi::Object)]
pub struct YDocWrapper {
    doc: RwLock<Doc>,
}

#[uniffi::export]
impl YDocWrapper {
    #[uniffi::constructor]
    pub fn new() -> Arc<Self> {
        Arc::new(Self {
            doc: RwLock::new(Doc::new()),
        })
    }

    /// Apply an encoded Yrs v1 update to this document.
    pub fn apply_update(&self, update: Vec<u8>) -> Result<(), YrsError> {
        let doc = self.doc.read().map_err(|_| YrsError::LockPoisoned)?;
        let mut txn = doc.transact_mut();
        let u = Update::decode_v1(&update).map_err(|e| YrsError::InvalidUpdate {
            reason: e.to_string(),
        })?;
        txn.apply_update(u)
            .map_err(|e| YrsError::ApplyUpdateFailed {
                reason: e.to_string(),
            })?;
        Ok(())
    }

    /// Encode the full document state as a Yrs v1 update (optionally since a state vector).
    pub fn encode_update(&self, since_state_vector: Option<Vec<u8>>) -> Result<Vec<u8>, YrsError> {
        let doc = self.doc.read().map_err(|_| YrsError::LockPoisoned)?;
        let txn = doc.transact();
        match since_state_vector {
            Some(sv_bytes) => {
                let sv = StateVector::decode_v1(&sv_bytes).map_err(|e| {
                    YrsError::InvalidStateVector {
                        reason: e.to_string(),
                    }
                })?;
                Ok(txn.encode_diff_v1(&sv))
            }
            None => Ok(txn.encode_state_as_update_v1(&StateVector::default())),
        }
    }

    /// Encode the current state vector.
    pub fn encode_state_vector(&self) -> Vec<u8> {
        let doc = self.doc.read().unwrap();
        let txn = doc.transact();
        txn.state_vector().encode_v1()
    }

    /// Get (or create) a named `YText` shared type.
    pub fn get_text(&self, name: String) -> Arc<YTextWrapper> {
        let doc = self.doc.read().unwrap();
        let text = doc.get_or_insert_text(name.as_str());
        Arc::new(YTextWrapper {
            doc: Arc::new(doc.clone()),
            name,
            _text: text,
        })
    }

    /// Get (or create) a named `YMap` shared type.
    pub fn get_map(&self, name: String) -> Arc<YMapWrapper> {
        let doc = self.doc.read().unwrap();
        let map = doc.get_or_insert_map(name.as_str());
        Arc::new(YMapWrapper {
            doc: Arc::new(doc.clone()),
            name,
            _map: map,
        })
    }
}

// ── YText ───────────────────────────────────────────────────────────────────

#[derive(uniffi::Object)]
pub struct YTextWrapper {
    doc: Arc<Doc>,
    name: String,
    _text: TextRef,
}

#[uniffi::export]
impl YTextWrapper {
    pub fn insert(&self, index: u32, text: String) {
        let text_ref = self.doc.get_or_insert_text(self.name.as_str());
        let mut txn = self.doc.transact_mut();
        text_ref.insert(&mut txn, index, text.as_str());
    }

    pub fn delete(&self, index: u32, length: u32) {
        let text_ref = self.doc.get_or_insert_text(self.name.as_str());
        let mut txn = self.doc.transact_mut();
        text_ref.remove_range(&mut txn, index, length);
    }

    pub fn get_content(&self) -> String {
        let text_ref = self.doc.get_or_insert_text(self.name.as_str());
        let txn = self.doc.transact();
        text_ref.get_string(&txn)
    }
}

// ── YMap ────────────────────────────────────────────────────────────────────

#[derive(uniffi::Object)]
pub struct YMapWrapper {
    doc: Arc<Doc>,
    name: String,
    _map: MapRef,
}

#[uniffi::export]
impl YMapWrapper {
    pub fn set(&self, key: String, value: String) {
        let map_ref = self.doc.get_or_insert_map(self.name.as_str());
        let mut txn = self.doc.transact_mut();
        map_ref.insert(&mut txn, key.as_str(), value.as_str());
    }

    pub fn delete(&self, key: String) {
        let map_ref = self.doc.get_or_insert_map(self.name.as_str());
        let mut txn = self.doc.transact_mut();
        map_ref.remove(&mut txn, key.as_str());
    }

    pub fn get(&self, key: String) -> Option<String> {
        let map_ref = self.doc.get_or_insert_map(self.name.as_str());
        let txn = self.doc.transact();
        map_ref.get(&txn, key.as_str()).and_then(|v| match v {
            yrs::Out::Any(yrs::Any::String(s)) => Some(s.to_string()),
            _ => None,
        })
    }

    pub fn entries(&self) -> Vec<YMapEntry> {
        let map_ref = self.doc.get_or_insert_map(self.name.as_str());
        let txn = self.doc.transact();
        map_ref
            .iter(&txn)
            .filter_map(|(k, v)| match v {
                yrs::Out::Any(yrs::Any::String(s)) => Some(YMapEntry {
                    key: k.to_string(),
                    value: s.to_string(),
                }),
                _ => None,
            })
            .collect()
    }
}

#[derive(uniffi::Record)]
pub struct YMapEntry {
    pub key: String,
    pub value: String,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_ytext_operations() {
        let doc = YDocWrapper::new();
        let text = doc.get_text("body".to_string());

        text.insert(0, "Hello".to_string());
        assert_eq!(text.get_content(), "Hello");

        text.insert(5, " World".to_string());
        assert_eq!(text.get_content(), "Hello World");

        text.delete(5, 6);
        assert_eq!(text.get_content(), "Hello");
    }

    #[test]
    fn test_ymap_operations() {
        let doc = YDocWrapper::new();
        let map = doc.get_map("metadata".to_string());

        map.set("author".to_string(), "Alice".to_string());
        assert_eq!(map.get("author".to_string()), Some("Alice".to_string()));

        map.set("title".to_string(), "Doc 1".to_string());
        let entries = map.entries();
        assert_eq!(entries.len(), 2);

        map.delete("author".to_string());
        assert_eq!(map.get("author".to_string()), None);
        assert_eq!(map.entries().len(), 1);
    }

    #[test]
    fn test_sync_between_docs() {
        let doc1 = YDocWrapper::new();
        let text1 = doc1.get_text("body".to_string());
        text1.insert(0, "Initial".to_string());

        let state_vector1 = doc1.encode_state_vector();
        let update1 = doc1.encode_update(None).unwrap();

        let doc2 = YDocWrapper::new();
        doc2.apply_update(update1).unwrap();
        let text2 = doc2.get_text("body".to_string());

        assert_eq!(text2.get_content(), "Initial");

        // Concurrent edits
        text1.insert(7, " A".to_string());
        text2.insert(7, " B".to_string());

        let update_from_1 = doc1.encode_update(Some(state_vector1)).unwrap();

        // Use state vector before doc2 makes changes, or get current state to generate an update
        let sv2_before = doc1.encode_state_vector();
        let update_from_2 = doc2.encode_update(Some(sv2_before)).unwrap();

        doc2.apply_update(update_from_1).unwrap();
        doc1.apply_update(update_from_2).unwrap();

        // Content should eventually converge
        assert_eq!(
            doc1.get_text("body".to_string()).get_content(),
            doc2.get_text("body".to_string()).get_content()
        );
    }

    #[test]
    fn test_invalid_bytes_return_error_instead_of_panicking() {
        let doc = YDocWrapper::new();
        assert!(matches!(
            doc.apply_update(vec![0xFF, 0xFE, 0xFD]),
            Err(YrsError::InvalidUpdate { .. })
        ));
        assert!(matches!(
            doc.encode_update(Some(vec![0xFF, 0xFE, 0xFD])),
            Err(YrsError::InvalidStateVector { .. })
        ));
    }
}
