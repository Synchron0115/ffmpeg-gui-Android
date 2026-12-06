package com.gui_ffmpeg.synchron;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;

/**
 * 手写 Binder 接口（等价于 aidl 生成的代码）：
 * 客户端在我们 App 进程，服务端是 Shizuku 以 shell 身份拉起的 BiliShellService。
 */
public interface IBiliShell extends IInterface {

    String DESCRIPTOR = "com.gui_ffmpeg.synchron.IBiliShell";
    int TRANSACTION_exec = 1;

    String exec(String cmd) throws RemoteException;

    abstract class Stub extends Binder implements IBiliShell {

        public Stub() {
            attachInterface(this, DESCRIPTOR);
        }

        public static IBiliShell asInterface(IBinder obj) {
            if (obj == null) {
                return null;
            }
            IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
            if (iin instanceof IBiliShell) {
                return (IBiliShell) iin;
            }
            return new Proxy(obj);
        }

        @Override
        public IBinder asBinder() {
            return this;
        }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == TRANSACTION_exec) {
                data.enforceInterface(DESCRIPTOR);
                String cmd = data.readString();
                String result = exec(cmd);
                if (reply != null) {
                    reply.writeNoException();
                    reply.writeString(result);
                }
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }

        private static final class Proxy implements IBiliShell {
            private final IBinder remote;

            Proxy(IBinder remote) {
                this.remote = remote;
            }

            @Override
            public IBinder asBinder() {
                return remote;
            }

            @Override
            public String exec(String cmd) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeString(cmd);
                    remote.transact(TRANSACTION_exec, data, reply, 0);
                    reply.readException();
                    return reply.readString();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }
        }
    }
}
