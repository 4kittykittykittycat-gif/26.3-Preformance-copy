package incari.client.mission;

import java.util.Base64;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The northern council's outline, seen from above: the yard, the stands, the great walls, the towers, the
 * gate and the whole building, everything but the land outside. It's a wall to players and to nobody
 * else, as high as the sky, made of no blocks: the ground just stops there. Any thread.
 */
public final class Bounds {

    private static final int LEFT = 40, TOP = 60, WIDE = 600, DEEP = 460;
    private static final int X = Region.COUNCIL.x + 192 + LEFT, Z = Region.COUNCIL.z + 208 + TOP;
    private static final byte[] IN = read(String.join("",
            "eNrt3b9v1DAUB3BHN2RBCn8BN7IisbQL4X9irRQjdvgHKvGn1Bsb4i8AT7BBhkpYwvUj6UW9NJzTe/a3bbh7nq4/7iPbeXZ8ueRZKSlSpEiRImWfUhEFELUmIhBVd5TGUwVtSiLVdG81w+vVQCXWsn",
            "+rHV6XA2WSpOs2tUOVPuRQQ++0myp9y6GG3nGbAKMcaugdPwRYDjVUJQxRkUHdNCpsoiKD2jZqXKkkavt+3cCoW0WoY6QaHEUwqhBKKKG2wz2gqGbvBdKd1P4LpAemDIYqRsu4TKpfMv0+/fzm/Hs2",
            "Vd785tTkUC/Pf4zOIj/7yPCJ1ORs1KrZjx0cit7OLuhZFAklVB6lY5RmU9FlnOFSIUpZLuWjVMulXJRyOIpwDYwfwli3n5SVOdlJfeEGw1n10Z7VxOmsGNUfq1DH286j/uymguZTtJuKxnsCZXHUJY",
            "4KOIoSKKpn5jImdUGcfp+lYrGLoxyOusJRkX5PogyOsjjK4SiPowKOIiClcZTBURZHtTjK4SgCUhpHGRxlcVR76JTDUR5HBRxFQErjKIOjLI5qcZTDUR5HBRxFQErjqH97K50KOIqEEkoooYQS6r+n",
            "VjiqTKd07OadzOVoRpWmy9EKR60PkGpxlDsqKi+uPC7aw1FRqyyKcLW6NfdVOGqNoTIZMGWEYk/uAKoV6jEoJxT7RLgsKuAoAlIaR3kcFXAUCSWUUEIJdXiUxlEGR1kctWkiiDI4ygollFCHQpkFzl",
            "d2kXO7lrOzUEIJJZRQ9ADXr/wir/Ut8rroMi/8yqV7ku9xlk3ZY/kuFWAZ0Bf04+/oSxy1wlHFkigFa2BQsG4/eMrjut3hajWlfuGoTzjqHeIOuk23F4j7+q6RrwXoFsG8Qb1MyuAoLfchCyWUUEIJ",
            "JdSyqLDE51L1Ep/hDdFkwYjnnUvcU9gV7NnwmmBPrDcEe46ecGFFuLCCDcD0WPewAN0RViXBwmp1WJTFHUFznxkHFC7YU4ez2z/dc0qKlAaXTqbBJbmpcal31riEQBUsb0vi1OBn0u8/XvIky0n+/W",
            "A5qzSsr64U7Ag6HNUqWAMtjgJms8Pl2Au8/PRz5ZKVNb/g93pkwgqKn/gvMmH5uYk6msmz3B3Or5oLXrK+WGB1I6NeM1M3RqKh++9n0amal4u1a8OTkhfrMSrMDSnFpgpuV8Upxcu9OUs1vFhPqBUz",
            "H7K/K30zK67m0zfvT7UzwcCkLK5WZqbbhdoROxgqdi7i57rXkXNRQgb+zV+e93sUZO4LEMm7kLJbgZ+eRtL3UPDTv1ulEnd28NNFhUmmwpTS6ftNACk9WeqodMrc/piXs4/JnkdMKKEUZ48qm7FjII",
            "iq75UyOEqjKK8UimpxlMVRBkdplbNrJ6hWk09YVxnU2Oo+TrqMbh8tMELX2LbJoLYLdN9V0NYZ1HbGcl0FTZ0eoqNqtd0rXTsFqJYrulFT+wxKjdaaVtVZ28w2N6OvMd0PKnND2PfXr171VVSQHW+f",
            "9pRWoH14YZvf9h0Ho2ocVeVMDdPRDaNWObPMdBi1KErhaqVevFZSpEiRIkXKIstfWDO73g=="));

    private Bounds() {}

    private static byte[] read(String packed) {
        byte[] out = new byte[(WIDE * DEEP + 7) / 8];
        Inflater inflater = new Inflater();
        inflater.setInput(Base64.getDecoder().decode(packed));
        try {
            inflater.inflate(out);
        } catch (DataFormatException e) {
            java.util.Arrays.fill(out, (byte) -1); // no wall, rather than nothing but wall
        } finally {
            inflater.end();
        }
        return out;
    }

    /** Whether a column is the council's. */
    static boolean in(int x, int z) {
        int dx = x - X, dz = z - Z;
        if (dx < 0 || dz < 0 || dx >= WIDE || dz >= DEEP) {
            return false;
        }
        int at = dz * WIDE + dx;
        return (IN[at >> 3] >> 7 - (at & 7) & 1) != 0;
    }

    static boolean in(double x, double z) {
        return in(Mth.floor(x), Mth.floor(z));
    }

    private static final int FLOOR = Mth.floor(Council.MIDDLE.y);

    /**
     * Whether a place is in the council's yard, at its floor or in what's been blown out of it: always under the open sky, so
     * always in daylight, and not black till the light of thousands of blocks gone at once is worked out. Any thread.
     */
    public static boolean open(int x, int y, int z) {
        return y <= FLOOR + 1 && y >= FLOOR - 14 && Council.inside(x + 0.5, z + 0.5, 0);
    }

    /** What a player moving through {@code sweep} runs into at the edge; nothing at all anywhere else. */
    public static void walls(double x, double z, AABB sweep, List<VoxelShape> into) {
        if (x < X || z < Z || x > X + WIDE || z > Z + DEEP || !in(x, z)) {
            return;
        }
        int x0 = Mth.floor(sweep.minX), x1 = Mth.floor(sweep.maxX), z0 = Mth.floor(sweep.minZ), z1 = Mth.floor(sweep.maxZ);
        if (x1 - x0 > 24 || z1 - z0 > 24) {
            return; // not walking, whatever it is
        }
        for (int cz = z0; cz <= z1; cz++) {
            for (int cx = x0; cx <= x1; cx++) {
                if (!in(cx, cz)) {
                    into.add(Shapes.create(cx, -128, cz, cx + 1, 1024, cz + 1));
                }
            }
        }
    }
}
