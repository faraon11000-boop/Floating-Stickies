package com.example.floatingnotes

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

object CloudSyncManager {

    private fun auth(): FirebaseAuth? = runCatching { FirebaseAuth.getInstance() }.getOrNull()
    private fun db(): FirebaseFirestore? = runCatching { FirebaseFirestore.getInstance() }.getOrNull()

    fun currentEmail(): String? = auth()?.currentUser?.email
    fun currentUid(): String? = auth()?.currentUser?.uid
    fun isSignedIn(): Boolean = currentUid() != null

    fun signIn(
        context: Context,
        email: String,
        password: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val a = auth() ?: return onResult(false, "Firebase not initialized")
        a.signInWithEmailAndPassword(email.trim(), password)
            .addOnSuccessListener {
                mergeLocalAndCloud(context, onResult)
            }
            .addOnFailureListener { e ->
                onResult(false, e.localizedMessage ?: "Sign in failed")
            }
    }

    fun signUp(
        context: Context,
        email: String,
        password: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val a = auth() ?: return onResult(false, "Firebase not initialized")
        a.createUserWithEmailAndPassword(email.trim(), password)
            .addOnSuccessListener {
                mergeLocalAndCloud(context, onResult)
            }
            .addOnFailureListener { e ->
                onResult(false, e.localizedMessage ?: "Create account failed")
            }
    }

    fun resetPassword(email: String, onResult: (Boolean, String?) -> Unit) {
        val a = auth() ?: return onResult(false, "Firebase not initialized")
        a.sendPasswordResetEmail(email.trim())
            .addOnSuccessListener { onResult(true, null) }
            .addOnFailureListener { e -> onResult(false, e.localizedMessage) }
    }

    fun signOut() {
        auth()?.signOut()
    }

    fun upsertNote(note: Note) {
        val uid = currentUid() ?: return
        val firestore = db() ?: return
        val data = hashMapOf(
            "id" to note.id,
            "title" to note.title,
            "content" to note.content,
            "color" to note.color.name,
            "category" to note.category,
            "updatedAt" to note.updatedAt
        )
        firestore.collection("users").document(uid)
            .collection("notes").document(note.id)
            .set(data)
    }

    fun deleteNote(noteId: String) {
        val uid = currentUid() ?: return
        val firestore = db() ?: return
        firestore.collection("users").document(uid)
            .collection("notes").document(noteId)
            .delete()
    }

    fun pushCategories(categories: List<String>) {
        val uid = currentUid() ?: return
        val firestore = db() ?: return
        firestore.collection("users").document(uid)
            .collection("meta").document("categories")
            .set(hashMapOf("list" to categories))
    }

    fun mergeLocalAndCloud(context: Context, onResult: (Boolean, String?) -> Unit) {
        val uid = currentUid() ?: return onResult(false, "Not signed in")
        val firestore = db() ?: return onResult(false, "Firestore unavailable")

        val localNotes = NoteRepository.getAll(context)
        val localCats = CategoryRepository.getAll(context)

        val userDoc = firestore.collection("users").document(uid)

        userDoc.collection("meta").document("categories").get()
            .addOnSuccessListener { catSnap ->
                @Suppress("UNCHECKED_CAST")
                val cloudCats = (catSnap.get("list") as? List<*>)
                    ?.mapNotNull { it?.toString()?.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?: emptyList()

                val mergedCats = linkedSetOf<String>()
                mergedCats.add(CategoryRepository.DEFAULT_CATEGORY)
                mergedCats.addAll(cloudCats)
                mergedCats.addAll(localCats)
                val finalCats = mergedCats.toList()
                CategoryRepository.replaceAllLocal(context, finalCats)
                if (finalCats != cloudCats) {
                    pushCategories(finalCats)
                }

                userDoc.collection("notes").get()
                    .addOnSuccessListener { notesSnap ->
                        val mergedMap = linkedMapOf<String, Note>()
                        for (doc in notesSnap.documents) {
                            val id = doc.getString("id") ?: doc.id
                            val colorName = doc.getString("color") ?: NoteColor.YELLOW.name
                            val color = runCatching { NoteColor.valueOf(colorName) }
                                .getOrDefault(NoteColor.YELLOW)
                            val note = Note(
                                id = id,
                                title = doc.getString("title") ?: "",
                                content = doc.getString("content") ?: "",
                                color = color,
                                category = (doc.getString("category") ?: "General").ifBlank { "General" },
                                updatedAt = doc.getLong("updatedAt") ?: 0L
                            )
                            mergedMap[id] = note
                        }

                        for (local in localNotes) {
                            val existing = mergedMap[local.id]
                            if (existing == null || local.updatedAt > existing.updatedAt) {
                                mergedMap[local.id] = local
                                upsertNote(local)
                            }
                        }

                        val finalNotes = mergedMap.values.sortedByDescending { it.updatedAt }
                        NoteRepository.replaceAllLocal(context, finalNotes)
                        onResult(true, null)
                    }
                    .addOnFailureListener { e ->
                        onResult(false, e.localizedMessage ?: "Failed to sync notes")
                    }
            }
            .addOnFailureListener { e ->
                onResult(false, e.localizedMessage ?: "Failed to sync categories")
            }
    }

    fun pullFromCloud(context: Context, onResult: (Boolean) -> Unit) {
        val uid = currentUid() ?: return onResult(false)
        val firestore = db() ?: return onResult(false)
        val userDoc = firestore.collection("users").document(uid)

        userDoc.collection("meta").document("categories").get()
            .addOnSuccessListener { catSnap ->
                if (catSnap.exists()) {
                    @Suppress("UNCHECKED_CAST")
                    val cloudCats = (catSnap.get("list") as? List<*>)
                        ?.mapNotNull { it?.toString()?.trim() }
                        ?.filter { it.isNotEmpty() }
                    if (!cloudCats.isNullOrEmpty()) {
                        CategoryRepository.replaceAllLocal(context, cloudCats)
                    }
                }
                userDoc.collection("notes").get()
                    .addOnSuccessListener { notesSnap ->
                        if (!notesSnap.metadata.isFromCache || !notesSnap.isEmpty) {
                            val cloudNotes = notesSnap.documents.map { doc ->
                                val id = doc.getString("id") ?: doc.id
                                val colorName = doc.getString("color") ?: NoteColor.YELLOW.name
                                val color = runCatching { NoteColor.valueOf(colorName) }
                                    .getOrDefault(NoteColor.YELLOW)
                                Note(
                                    id = id,
                                    title = doc.getString("title") ?: "",
                                    content = doc.getString("content") ?: "",
                                    color = color,
                                    category = (doc.getString("category") ?: "General").ifBlank { "General" },
                                    updatedAt = doc.getLong("updatedAt") ?: 0L
                                )
                            }.sortedByDescending { it.updatedAt }
                            NoteRepository.replaceAllLocal(context, cloudNotes)
                        }
                        onResult(true)
                    }
                    .addOnFailureListener { onResult(false) }
            }
            .addOnFailureListener { onResult(false) }
    }
}
