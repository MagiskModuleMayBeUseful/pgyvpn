package dev.pgyvpn.host;

final class Ip {
    private Ip() {
    }

    static String fromLeLong(long value) {
        return ((value >> 0) & 255) + "."
                + ((value >> 8) & 255) + "."
                + ((value >> 16) & 255) + "."
                + ((value >> 24) & 255);
    }

    static int prefixFromMask(String mask) {
        String[] parts = mask.split("\\.");
        if (parts.length != 4) {
            return 0;
        }
        int bits = 0;
        for (String part : parts) {
            try {
                int octet = Integer.parseInt(part);
                if (octet < 0 || octet > 255) {
                    return 0;
                }
                bits += Integer.bitCount(octet);
            } catch (NumberFormatException e) {
                return 0;
            }
        }
        return bits;
    }

    static String networkAddress(String address, String mask) {
        String[] addressParts = address.split("\\.");
        String[] maskParts = mask.split("\\.");
        if (addressParts.length != 4 || maskParts.length != 4) {
            return address;
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            int a;
            int m;
            try {
                a = Integer.parseInt(addressParts[i]);
                m = Integer.parseInt(maskParts[i]);
            } catch (NumberFormatException e) {
                return address;
            }
            if (i > 0) {
                builder.append('.');
            }
            builder.append(a & m);
        }
        return builder.toString();
    }

    static boolean isIPv4(String address) {
        String[] parts = address.split("\\.");
        if (parts.length != 4) {
            return false;
        }
        for (String part : parts) {
            try {
                int octet = Integer.parseInt(part);
                if (octet < 0 || octet > 255) {
                    return false;
                }
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return true;
    }

    static String cidr(String address, int prefix) {
        return address + "/" + prefix;
    }
}
