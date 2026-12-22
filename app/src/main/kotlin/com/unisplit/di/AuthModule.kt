package com.unisplit.di

import com.unisplit.BuildConfig
import com.unisplit.data.auth.SupabaseAuthConfig
import com.unisplit.data.auth.SupabaseAuthRepository
import com.unisplit.data.auth.SupabaseServices
import com.unisplit.data.auth.UnconfiguredAuthRepository
import com.unisplit.domain.auth.AuthRepository
import com.unisplit.domain.auth.CompletePasswordResetUseCase
import com.unisplit.domain.auth.DeleteAccountUseCase
import com.unisplit.domain.auth.ObserveAuthStateUseCase
import com.unisplit.domain.auth.RefreshSessionUseCase
import com.unisplit.domain.auth.RequestEmailChangeUseCase
import com.unisplit.domain.auth.RequestPasswordResetUseCase
import com.unisplit.domain.auth.ResendSignupEmailOtpUseCase
import com.unisplit.domain.auth.SignInWithEmailUseCase
import com.unisplit.domain.auth.SignInWithGoogleUseCase
import com.unisplit.domain.auth.SignOutUseCase
import com.unisplit.domain.auth.SignUpWithEmailUseCase
import com.unisplit.domain.auth.UpdateDisplayNameUseCase
import com.unisplit.domain.auth.VerifyEmailChangeOtpUseCase
import com.unisplit.domain.auth.VerifyEmailOtpUseCase
import com.unisplit.domain.auth.VerifyPasswordResetOtpUseCase
import com.unisplit.presentation.account.AccountManagementUseCases
import com.unisplit.presentation.auth.AndroidGoogleCredentialClient
import com.unisplit.presentation.auth.AuthUseCases
import com.unisplit.presentation.auth.AuthViewModel
import com.unisplit.presentation.auth.GoogleCredentialClient
import com.unisplit.presentation.auth.GoogleSignInNonceGenerator
import com.unisplit.presentation.auth.PasswordRecoverySessionStore
import com.unisplit.presentation.auth.SecureGoogleSignInNonceGenerator
import com.unisplit.presentation.auth.SharedPreferencesPasswordRecoverySessionStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AuthModule {
    @Provides
    @Singleton
    fun provideSupabaseAuthConfig(): SupabaseAuthConfig = SupabaseAuthConfig(
        supabaseUrl = BuildConfig.SUPABASE_URL,
        supabaseAnonKey = BuildConfig.SUPABASE_ANON_KEY,
        googleWebClientId = BuildConfig.GOOGLE_WEB_CLIENT_ID
    )

    @Provides
    @Named(AuthViewModel.GOOGLE_SIGN_IN_CONFIGURED_QUALIFIER)
    fun provideGoogleSignInConfigured(config: SupabaseAuthConfig): Boolean =
        config.isGoogleSignInConfigured

    @Provides
    @Singleton
    fun provideSupabaseServices(config: SupabaseAuthConfig): SupabaseServices =
        SupabaseServices(config)

    @Provides
    @Singleton
    fun provideAuthRepository(
        config: SupabaseAuthConfig,
        services: SupabaseServices
    ): AuthRepository = services.authDataSource()?.let { SupabaseAuthRepository(config, it) }
        ?: UnconfiguredAuthRepository()

    @Provides
    fun provideAuthUseCases(repo: AuthRepository): AuthUseCases = AuthUseCases(
        observeAuthState = ObserveAuthStateUseCase(repo),
        signUpWithEmail = SignUpWithEmailUseCase(repo),
        signInWithEmail = SignInWithEmailUseCase(repo),
        signInWithGoogle = SignInWithGoogleUseCase(repo),
        signOut = SignOutUseCase(repo),
        refreshSession = RefreshSessionUseCase(repo),
        verifyEmailOtp = VerifyEmailOtpUseCase(repo),
        resendSignupEmailOtp = ResendSignupEmailOtpUseCase(repo),
        requestPasswordReset = RequestPasswordResetUseCase(repo),
        verifyPasswordResetOtp = VerifyPasswordResetOtpUseCase(repo),
        completePasswordReset = CompletePasswordResetUseCase(repo)
    )

    @Provides
    fun provideAccountManagementUseCases(repo: AuthRepository): AccountManagementUseCases =
        AccountManagementUseCases(
            updateDisplayName = UpdateDisplayNameUseCase(repo),
            requestEmailChange = RequestEmailChangeUseCase(repo),
            verifyEmailChangeOtp = VerifyEmailChangeOtpUseCase(repo),
            deleteAccount = DeleteAccountUseCase(repo)
        )

    @Provides
    @Singleton
    fun provideGoogleSignInNonceGenerator(
        impl: SecureGoogleSignInNonceGenerator
    ): GoogleSignInNonceGenerator = impl

    @Provides
    @Singleton
    fun provideGoogleCredentialClient(impl: AndroidGoogleCredentialClient): GoogleCredentialClient =
        impl

    @Provides
    @Singleton
    fun providePasswordRecoverySessionStore(
        impl: SharedPreferencesPasswordRecoverySessionStore
    ): PasswordRecoverySessionStore = impl
}
