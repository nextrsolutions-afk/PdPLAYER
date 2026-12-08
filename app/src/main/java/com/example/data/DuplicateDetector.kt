package com.example.data

import android.net.Uri
import com.example.model.CachedFileHash
import com.example.model.DuplicateGroup
import com.example.model.DuplicateScanHistoryEntry
import com.example.model.DuplicateScanProgress
import com.example.model.ScannedFileCandidate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class DuplicateScanOutput(
    val groups: List<DuplicateGroup>,
    val updatedHashCache: Map<String, CachedFileHash>,
    val historyEntry: DuplicateScanHistoryEntry
)

class DuplicateDetector(private val storage: MediaStorage) {

    suspend fun scanForDuplicates(
        candidates: List<ScannedFileCandidate>,
        existingHashCache: Map<String, CachedFileHash>,
        onProgress: (DuplicateScanProgress) -> Unit = {}
    ): DuplicateScanOutput = withContext(Dispatchers.IO) {
        val validCandidates = candidates.filter { it.sizeBytes > 0L }
        val sizeBuckets = validCandidates.groupBy { it.sizeBytes }.values.filter { it.size >= 2 }
        val toInspect = sizeBuckets.flatten()

        onProgress(
            DuplicateScanProgress(
                isScanning = true,
                phaseLabel = "Grouping by file size…",
                processedCount = 0,
                totalCount = toInspect.size
            )
        )

        val updatedCache = existingHashCache.toMutableMap()
        val hashedPairs = mutableListOf<Pair<String, ScannedFileCandidate>>()

        try {
            toInspect.forEachIndexed { index, candidate ->
                currentCoroutineContext().ensureActive()
                onProgress(
                    DuplicateScanProgress(
                        isScanning = true,
                        phaseLabel = "Verifying SHA-256 content hashes…",
                        processedCount = index + 1,
                        totalCount = toInspect.size,
                        currentFileName = candidate.name
                    )
                )

                val cached = updatedCache[candidate.id]
                val hash = if (cached != null &&
                    cached.sizeBytes == candidate.sizeBytes &&
                    cached.modifiedAt == candidate.modifiedAt &&
                    cached.sha256.isNotBlank()
                ) {
                    cached.sha256
                } else {
                    val computed = when {
                        !candidate.localFilePath.isNullOrBlank() ->
                            storage.computeSha256ForFile(File(candidate.localFilePath))
                        !candidate.externalUriString.isNullOrBlank() ->
                            storage.computeSha256ForUri(Uri.parse(candidate.externalUriString))
                        else -> null
                    }
                    if (!computed.isNullOrBlank()) {
                        updatedCache[candidate.id] = CachedFileHash(
                            sizeBytes = candidate.sizeBytes,
                            modifiedAt = candidate.modifiedAt,
                            sha256 = computed
                        )
                    }
                    computed
                }

                if (!hash.isNullOrBlank()) {
                    hashedPairs.add(hash to candidate)
                }
            }

            val groups = hashedPairs
                .groupBy { (hash, cand) -> cand.sizeBytes to hash }
                .values
                .filter { it.size >= 2 }
                .map { groupEntries ->
                    val first = groupEntries.first()
                    DuplicateGroup(
                        sha256 = first.first,
                        sizeBytes = first.second.sizeBytes,
                        files = groupEntries.map { it.second }
                            .sortedBy { it.modifiedAt }
                    )
                }
                .sortedByDescending { it.reclaimableBytes }

            val reclaimable = groups.sumOf { it.reclaimableBytes }
            val duplicateFileCount = groups.sumOf { it.files.size }
            val historyEntry = DuplicateScanHistoryEntry(
                id = "scan_${UUID.randomUUID().toString().take(8)}",
                scannedAt = System.currentTimeMillis(),
                filesScanned = validCandidates.size,
                duplicateGroupCount = groups.size,
                duplicateFileCount = duplicateFileCount,
                reclaimableBytes = reclaimable,
                cancelled = false
            )

            onProgress(
                DuplicateScanProgress(
                    isScanning = false,
                    phaseLabel = "Complete",
                    processedCount = toInspect.size,
                    totalCount = toInspect.size
                )
            )

            DuplicateScanOutput(
                groups = groups,
                updatedHashCache = updatedCache,
                historyEntry = historyEntry
            )
        } catch (ce: CancellationException) {
            onProgress(DuplicateScanProgress(isScanning = false, phaseLabel = "Cancelled"))
            throw ce
        }
    }
}
