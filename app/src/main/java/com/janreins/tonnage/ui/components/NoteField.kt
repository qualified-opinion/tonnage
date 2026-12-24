package com.janreins.tonnage.ui.components

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization

/** Longer than anyone types between sets; an imported note above it can still be shortened. */
const val MAX_NOTE_LENGTH = 1000

/** A note that saves as you type. [id] is the row it belongs to: another one starts from its own [saved] text. */
@Composable
fun NoteField(id: Long, saved: String, label: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    var text by rememberSaveable(id) { mutableStateOf(saved) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            if (it.length <= MAX_NOTE_LENGTH || it.length < text.length) {
                text = it
                onChange(it)
            }
        },
        label = { Text(label) },
        maxLines = 5,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = modifier,
    )
}
