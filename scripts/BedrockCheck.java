// SPDX-License-Identifier: GPL-3.0-or-later
// Standalone offline compatibility test. This class is never included in the plugin.
import java.util.UUID;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import org.cloudburstmc.protocol.bedrock.codec.v2259.Bedrock_v2259;
import org.cloudburstmc.protocol.bedrock.data.PacketCompressionAlgorithm;
import org.cloudburstmc.protocol.bedrock.packet.NetworkSettingsPacket;
import org.cloudburstmc.protocol.bedrock.packet.RequestNetworkSettingsPacket;
import org.geysermc.floodgate.api.FloodgateApi;
import org.geysermc.floodgate.api.SimpleFloodgateApi;

public class BedrockCheck
{
    public static void main(String[] args) throws Exception
    {
        FloodgateApi api = new SimpleFloodgateApi();
        UUID synthetic = UUID.fromString(args[0]);
        assert api.createJavaPlayerId(0x00090123456789abL).equals(synthetic);
        assert api.isFloodgateId(synthetic);
        assert !api.isFloodgateId(UUID.fromString(args[1]));
        assert !api.isFloodgatePlayer(synthetic); // A cached ID is not a connected player.

        var codec = Bedrock_v2259.CODEC;
        var helper = codec.createHelper();
        assert codec.getPacketDefinition(RequestNetworkSettingsPacket.class).getId() == 193;
        assert codec.getPacketDefinition(NetworkSettingsPacket.class).getId() == 143;
        ByteBuf data = Unpooled.buffer().writeBytes(ByteBufUtil.decodeHexDump(args[2]));
        try
        {
            var request = (RequestNetworkSettingsPacket) codec.tryDecode(helper, data, 193);
            assert !data.isReadable() && request.getProtocolVersion() == codec.getProtocolVersion();
            var response = new NetworkSettingsPacket();
            response.setCompressionAlgorithm(PacketCompressionAlgorithm.ZLIB);
            response.setCompressionThreshold(512);
            response.setSctpRecoveryProfile(NetworkSettingsPacket.SctpRecoveryProfile.DEFAULT);
            data.clear();
            codec.tryEncode(helper, data, response);
            System.out.println("SETTINGS " + ByteBufUtil.hexDump(data));
            assert codec.tryDecode(helper, data, 143).equals(response);
            assert !data.isReadable();
        }
        finally
        {
            data.release();
        }
    }
}
