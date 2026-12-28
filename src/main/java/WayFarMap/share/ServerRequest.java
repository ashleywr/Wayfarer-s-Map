package WayFarMap.share;

import cpw.mods.fml.common.network.simpleimpl.IMessage;

/** An inbound message and the authenticated player or player ID it belongs to. */
final class ServerRequest<P, M extends IMessage> {

    final P sender;
    final M message;

    ServerRequest(P sender, M message) {
        this.sender = sender;
        this.message = message;
    }
}
