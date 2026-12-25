package com.voiceos.app.ui.security

import com.voiceos.app.domain.model.VaultCredential
import com.voiceos.app.domain.repository.CredentialVaultRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class CredentialVaultViewModelTest {
    @get:Rule
    val mainDispatcherRule = VaultMainDispatcherRule()

    @Test
    fun revealedSecretHidesAfterSessionTimeout() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeCredentialVaultRepository()
        val viewModel = CredentialVaultViewModel(repository)
        runCurrent()

        viewModel.toggleSecretVisibility("credential-1")
        runCurrent()
        assertEquals("first-secret", viewModel.uiState.value.revealedSecrets["credential-1"])

        advanceTimeBy(30_000)
        runCurrent()
        assertNull(viewModel.uiState.value.revealedSecrets["credential-1"])
    }

    @Test
    fun credentialCanBeUpdatedAndDeleted() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeCredentialVaultRepository()
        val viewModel = CredentialVaultViewModel(repository)
        runCurrent()

        viewModel.updateCredential("credential-1", "Personal account", "replacement")
        runCurrent()
        assertEquals("Personal account", viewModel.uiState.value.credentials.single().label)
        assertEquals("replacement", repository.secrets["credential-1"])

        viewModel.deleteCredential("credential-1")
        runCurrent()
        assertEquals(emptyList<VaultCredential>(), viewModel.uiState.value.credentials)
        assertEquals(false, repository.secrets.containsKey("credential-1"))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class VaultMainDispatcherRule(
    val dispatcher: TestDispatcher = StandardTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}

private class FakeCredentialVaultRepository : CredentialVaultRepository {
    private val credentials = mutableListOf(VaultCredential("credential-1", "Account"))
    val secrets = mutableMapOf("credential-1" to "first-secret")

    override suspend fun isAvailable() = true
    override suspend fun listCredentials() = credentials.toList()
    override suspend fun saveCredential(label: String, secret: String) {
        val id = "credential-${credentials.size + 1}"
        credentials += VaultCredential(id, label)
        secrets[id] = secret
    }

    override suspend fun updateCredential(id: String, label: String, secret: String) {
        val index = credentials.indexOfFirst { it.id == id }
        if (index >= 0) credentials[index] = VaultCredential(id, label)
        secrets[id] = secret
    }

    override suspend fun readSecret(id: String) =
        secrets[id] ?: error("Credential does not exist.")

    override suspend fun deleteCredential(id: String) {
        credentials.removeAll { it.id == id }
        secrets.remove(id)
    }
}
