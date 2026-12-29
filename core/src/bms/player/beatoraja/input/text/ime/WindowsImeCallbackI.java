package bms.player.beatoraja.input.text.ime;

import org.lwjgl.system.APIUtil;
import org.lwjgl.system.CallbackI;
import org.lwjgl.system.Pointer;
import org.lwjgl.system.libffi.FFICIF;
import static org.lwjgl.system.libffi.LibFFI.*;
import static org.lwjgl.system.MemoryUtil.*;

/** LWJGL 3.3.3 向けの 6 引数 Win32 SUBCLASSPROC 用 FFICIF 定義とマーシャリング。 */
@FunctionalInterface
interface WindowsImeCallbackI extends CallbackI {
    FFICIF CIF = APIUtil.apiCreateCIF(APIUtil.apiStdcall(), ffi_type_pointer,
            ffi_type_pointer, ffi_type_uint32, ffi_type_pointer, ffi_type_pointer, ffi_type_pointer, ffi_type_pointer);

    @Override default FFICIF getCallInterface() { return CIF; }

    @Override default void callback(long result,long args) {
        APIUtil.apiClosureRetP(result, invoke(address(args,0),
                memGetInt(memGetAddress(args+Pointer.POINTER_SIZE)), address(args,2), address(args,3), address(args,4), address(args,5)));
    }

    long invoke(long hwnd,int message,long w,long l,long id,long data);

    private static long address(long args,int n) { return memGetAddress(memGetAddress(args+(long)n*Pointer.POINTER_SIZE)); }
}
