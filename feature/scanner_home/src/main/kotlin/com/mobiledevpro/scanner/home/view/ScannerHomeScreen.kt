package com.mobiledevpro.scanner.home.view

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.mobiledevpro.domain.model.ScannedDocument
import com.mobiledevpro.scanner.home.view.component.DocumentCard
import com.mobiledevpro.scanner.home.view.component.GalleryPerspectiveEditor
import com.mobiledevpro.scanner.home.view.state.ScannerHomeUIState
import com.mobiledevpro.scanner.home.view.vm.ScannerHomeViewModel
import com.mobiledevpro.ui.component.ScreenBackground
import com.mobiledevpro.ui.ext.findActivity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerHomeScreen(
    viewModel: ScannerHomeViewModel,
    onOpenDocument: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context.findActivity()
    var scanMenuExpanded by remember { mutableStateOf(false) }

    val scannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val pages = scanResult?.pages
            if (!pages.isNullOrEmpty()) {
                val uris = pages.map { it.imageUri }
                viewModel.onImagesSelected(uris)
            } else if (scanResult?.pdf != null) {
                Toast.makeText(context, "PDF generado desde cámara", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 25)
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.onGalleryImagesPicked(uris)
        }
    }

    fun launchDocumentScanner() {
        val currentActivity = activity
        if (currentActivity == null) {
            Toast.makeText(context, "No pude abrir la cámara aquí", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val options = GmsDocumentScannerOptions.Builder()
                .setGalleryImportAllowed(true)
                .setPageLimit(20)
                .setResultFormats(
                    GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                    GmsDocumentScannerOptions.RESULT_FORMAT_PDF
                )
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .build()

            val client = GmsDocumentScanning.getClient(options)
            client.getStartScanIntent(currentActivity)
                .addOnSuccessListener { intentSender ->
                    scannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                }
                .addOnFailureListener { err ->
                    Toast.makeText(
                        context,
                        "Escáner ML Kit no disponible (${err.localizedMessage ?: "usa galería"})",
                        Toast.LENGTH_SHORT
                    ).show()
                }
        }.onFailure { err ->
            Toast.makeText(
                context,
                "No se pudo iniciar el escáner (${err.localizedMessage ?: "usa galería"})",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val successState = uiState as? ScannerHomeUIState.Success
    LaunchedEffect(successState?.newlyCreatedDocId) {
        val createdId = successState?.newlyCreatedDocId
        if (createdId != null) {
            viewModel.consumeCreatedDocNavigation()
            onOpenDocument(createdId)
        }
    }

    ScreenBackground {
        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.surface,
                floatingActionButton = {
                    Box {
                        SmallFloatingActionButton(
                            onClick = { scanMenuExpanded = !scanMenuExpanded },
                            shape = RoundedCornerShape(16.dp),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DocumentScanner,
                                    contentDescription = "Opciones de escaneo",
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Escanear",
                                    style = MaterialTheme.typography.labelMedium
                                )
                                Icon(
                                    imageVector = if (scanMenuExpanded) {
                                        Icons.Rounded.ExpandLess
                                    } else {
                                        Icons.Rounded.ExpandMore
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = scanMenuExpanded,
                            onDismissRequest = { scanMenuExpanded = false },
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Cámara",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.CameraAlt,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    scanMenuExpanded = false
                                    launchDocumentScanner()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Galería",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.PhotoLibrary,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    scanMenuExpanded = false
                                    galleryPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            )
                        }
                    }
                }
            ) { innerPadding ->
                when (val state = uiState) {
                    is ScannerHomeUIState.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }

                    is ScannerHomeUIState.Fail -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    is ScannerHomeUIState.Success -> {
                        ScannerHomeContent(
                            documents = state.documents,
                            searchQuery = state.searchQuery,
                            isBuildingPdf = state.isBuildingPdf,
                            statusBanner = state.statusBanner,
                            onSearchChanged = viewModel::onSearchQueryChanged,
                            onOpenDocument = onOpenDocument,
                            onDeleteDocument = viewModel::onDeleteDocument,
                            onDismissBanner = viewModel::dismissBanner,
                            modifier = Modifier.padding(innerPadding)
                        )
                    }
                }
            }

            if (successState?.isDetectingQuads == true) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.52f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                                Text(
                                    text = "Detectando bordes y perspectiva...",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            }

            if (successState != null && successState.galleryDrafts.isNotEmpty()) {
                GalleryPerspectiveEditor(
                    drafts = successState.galleryDrafts,
                    activeIndex = successState.activeDraftIndex,
                    loadPreviewBitmap = viewModel::loadPreviewBitmap,
                    onSelectPage = viewModel::onSelectDraftPage,
                    onQuadChanged = viewModel::onUpdateActiveDraftQuad,
                    onResetAuto = viewModel::onResetActiveDraftQuadToAuto,
                    onSetFull = viewModel::onSetActiveDraftQuadFull,
                    onRotateClockwise = viewModel::onRotateActiveDraftClockwise,
                    onCancel = viewModel::onCancelGalleryEditor,
                    onConfirm = { viewModel.onConfirmGalleryDrafts() }
                )
            }
        }
    }
}

@Composable
private fun ScannerHomeContent(
    documents: List<ScannedDocument>,
    searchQuery: String,
    isBuildingPdf: Boolean,
    statusBanner: String?,
    onSearchChanged: (String) -> Unit,
    onOpenDocument: (String) -> Unit,
    onDeleteDocument: (ScannedDocument) -> Unit,
    onDismissBanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 18.dp,
            end = 18.dp,
            top = 18.dp,
            bottom = 92.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "Tus PDFs",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChanged,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(22.dp),
                placeholder = { Text("Buscar por nombre...") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChanged("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Limpiar búsqueda"
                            )
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                )
            )
        }

        item {
            AnimatedVisibility(visible = isBuildingPdf) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp
                        )
                        Text(
                            text = "Armando tu PDF limpio...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
        }

        item {
            AnimatedVisibility(visible = statusBanner != null && !isBuildingPdf) {
                statusBanner?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = onDismissBanner) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Cerrar aviso"
                                )
                            }
                        }
                    }
                }
            }
        }

        if (documents.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DocumentScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = if (searchQuery.isBlank()) {
                                "Aún no escaneas nada"
                            } else {
                                "No hay PDFs con \"$searchQuery\""
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (searchQuery.isBlank()) {
                                "Toca \"Escanear PDF\" o sube fotos de tu galería para armar el primero."
                            } else {
                                "Prueba con otro nombre o borra el filtro."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                }
            }
        } else {
            items(documents, key = { it.id }) { doc ->
                DocumentCard(
                    document = doc,
                    onClick = { onOpenDocument(doc.id) },
                    onDeleteClick = { onDeleteDocument(doc) }
                )
            }
        }
    }
}
