package edu.virginia.cs4720.eta.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import edu.virginia.cs4720.eta.data.Friend

/**
 * "Share with": one checkbox row per friend. Only the friends you check can see the item,
 * in their Friends → Shared with me page.
 */
@Composable
fun FriendPicker(
    friends: List<Friend>,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (friends.isEmpty()) {
            Text("Add friends on the Friends tab to share with them.", fontSize = 14.sp, color = Quiet)
        }
        friends.forEach { f ->
            val on = f.uid in selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .border(1.dp, Line)
                    .background(if (on) Sky else Paper)
                    .toggleable(value = on, onValueChange = { onToggle(f.uid) }, role = Role.Checkbox)
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(22.dp).border(1.dp, Line).background(if (on) Fill else Paper),
                    contentAlignment = Alignment.Center,
                ) {
                    if (on) Text("✓", color = OnFill, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    f.displayName.ifBlank { "Friend" },
                    modifier = Modifier.weight(1f).padding(start = 10.dp),
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
        val count = friends.count { it.uid in selected }
        Text(
            if (count == 0) "Only you can see this." else "Shared with $count friend${if (count == 1) "" else "s"}.",
            fontSize = 13.sp, color = Quiet,
        )
    }
}

/** Pick friends to share one saved route with. */
@Composable
fun ShareDialog(
    title: String,
    friends: List<Friend>,
    initial: Set<String>,
    onSave: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var picked by rememberSaveable(initial) { mutableStateOf(initial.toList()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Cream,
        title = { Text(title, fontFamily = Alata) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FriendPicker(friends, picked.toSet(), onToggle = { id ->
                    picked = if (id in picked) picked - id else picked + id
                })
            }
        },
        confirmButton = { TextButton(onClick = { onSave(picked.toSet()) }) { Text("Save", color = Ink, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Ink) } },
    )
}
