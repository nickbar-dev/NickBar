package com.example.nickbar

import android.app.Activity
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.util.UnstableApi
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@UnstableApi
@Composable
internal fun DeleteTracks(vm: PlayerViewModel, audioGranted: Boolean) {
    val ctx = LocalContext.current
    val scope = vm.viewModelScope
    val targets = vm.deleteTargets
    fun finish(mediaDeleted: List<Track>, documents: List<Track>) {
        scope.launch {
            val removed = withContext(Dispatchers.IO) {
                documents.filter { runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, it.uri) }.getOrDefault(false) }
            }
            vm.finishDeletion((mediaDeleted + removed).map { it.id }.toSet(), audioGranted)
            if (removed.size < documents.size)
                Toast.makeText(ctx, ui(R.string.nb_alguns_arquivos_nao_puderam_ser_excluidos_verifique_a_permissao_da_pas), Toast.LENGTH_LONG).show()
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val (media, documents) = vm.deleteTargets.partition { it.uri.authority == MediaStore.AUTHORITY }
            finish(media, documents)
        } else vm.cancelDeletion()
    }
    if (targets.isEmpty() || vm.deleting) return
    NickBarDialog(onDismissRequest = vm::cancelDeletion,
        title = { Text(ui(R.string.nb_excluir_do_dispositivo_question)) },
        text = { Text(if (targets.size == 1) targets.first().fileName else ui(R.string.nb_1_s_arquivos_selecionados, targets.size)) },
        dismissButton = { NbTextButton(onClick = vm::cancelDeletion) { Text(ui(R.string.nb_cancelar)) } },
        confirmButton = { NbTextButton(onClick = {
            vm.deleting = true
            val (media, documents) = targets.partition { it.uri.authority == MediaStore.AUTHORITY }
            if (media.isEmpty()) finish(emptyList(), documents)
            else try {
                val request = MediaStore.createDeleteRequest(ctx.contentResolver, media.map { it.uri })
                launcher.launch(IntentSenderRequest.Builder(request.intentSender).build())
            } catch (_: Exception) {
                vm.cancelDeletion()
                Toast.makeText(ctx, ui(R.string.nb_nao_foi_possivel_solicitar_a_exclusao), Toast.LENGTH_LONG).show()
            }
        }) { Text(ui(R.string.nb_excluir)) } })
}
