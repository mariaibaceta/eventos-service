import {
  InteractionRequiredAuthError,
  PublicClientApplication,
  type AccountInfo,
} from '@azure/msal-browser'

const clientId = import.meta.env.VITE_AZURE_CLIENT_ID
const permiso = { scopes: [`api://${clientId}/acceso`] }

/** Inicio de sesión con Azure (Authorization Code + PKCE). El token queda en sessionStorage, solo para esta pestaña. */
const msal = new PublicClientApplication({
  auth: {
    clientId,
    authority: import.meta.env.VITE_AZURE_AUTHORITY,
    redirectUri: window.location.origin + import.meta.env.BASE_URL,
    postLogoutRedirectUri: window.location.origin + import.meta.env.BASE_URL,
  },
  cache: { cacheLocation: 'sessionStorage' },
})

/** Completa el regreso desde Azure, si corresponde, y devuelve la cuenta con sesión iniciada. */
export async function iniciar(): Promise<AccountInfo | null> {
  await msal.initialize()
  const regreso = await msal.handleRedirectPromise()
  const cuenta = regreso?.account ?? msal.getAllAccounts()[0] ?? null
  msal.setActiveAccount(cuenta)
  return cuenta
}

export const iniciarSesion = () => msal.loginRedirect({ ...permiso, prompt: 'select_account' })

export const cerrarSesion = () => msal.logoutRedirect({ account: msal.getActiveAccount() })

/** Token de acceso vigente; si Azure pide identificarse de nuevo, lleva a la pantalla de inicio de sesión. */
export async function obtenerToken(): Promise<string> {
  try {
    return (await msal.acquireTokenSilent(permiso)).accessToken
  } catch (error) {
    if (error instanceof InteractionRequiredAuthError) {
      await msal.acquireTokenRedirect(permiso)
    }
    throw error
  }
}
